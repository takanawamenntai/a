package app.smartalarm.patches

import app.morphe.patcher.patch.*
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val ALARM = "Ljp/tanyu/SmartAlarm/AlarmKlaxon;"
private const val GUARD = "Ljp/tanyu/SmartAlarm/AlarmKlaxonStopGuard;"
private const val RECEIVER = "Ljp/tanyu/SmartAlarm/AlarmDirectStopReceiver;"
private const val BRIDGE = "Lapp/smartalarm/extension/BandAlarmBridge;"
private const val CONTEXT = "Landroid/content/Context;"
private const val INTENT = "Landroid/content/Intent;"
private const val STRING = "Ljava/lang/String;"

val smartAlarmBandControl = patch(
    name = "Smart Alarm - Xiaomi Smart Band stop (experimental)",
    description = "Xiaomi Smart Band 10 / Mi Fitness用。スマートウォッチ通知を有効にすると、鳴動中だけバンドの音楽操作の一時停止でアラームを停止できます。Android 9以上。実機未検証。Android経由のメディアキーも停止に使えるため注意。",
    default = false,
) {
    compatibleWith(
        Compatibility(name = "Smart Alarm", packageName = "jp.tanyu.SmartAlarm", targets = listOf(AppTarget(version = "3.1.5"))),
        Compatibility(name = "Smart Alarm (Morphe clone)", packageName = "jp.tanyu.SmartAlarm.morphe", targets = listOf(AppTarget(version = "3.1.5")))
    )
    extendWith("extensions/extension.mpe")
    execute {
        val alarm = mutableClassDefBy(ALARM)
        val guard = mutableClassDefBy(GUARD)
        val receiver = mutableClassDefBy(RECEIVER)
        val state = mutableClassDefBy("Ljp/tanyu/SmartAlarm/AlarmKlaxonStopGuard\$State;")
        fun checkMethod(name: String, params: List<String>, returnType: String, actualName: String, actualParams: List<CharSequence>, actualReturn: String) =
            actualName == name && actualParams.map { it.toString() } == params && actualReturn == returnType
        val start = alarm.methods.singleOrNull {
            checkMethod("onStart", listOf(INTENT, "I"), "V", it.name, it.parameterTypes, it.returnType)
        } ?: throw PatchException("AlarmKlaxon onStart not found")
        val destroy = alarm.methods.singleOrNull {
            checkMethod("onDestroy", emptyList(), "V", it.name, it.parameterTypes, it.returnType)
        } ?: throw PatchException("AlarmKlaxon onDestroy not found")
        val stop = guard.methods.singleOrNull {
            checkMethod("requestStop", listOf(CONTEXT, STRING), "V", it.name, it.parameterTypes, it.returnType)
        } ?: throw PatchException("Alarm stop guard missing")
        val direct = receiver.methods.singleOrNull {
            checkMethod("onReceive", listOf(CONTEXT, INTENT), "V", it.name, it.parameterTypes, it.returnType)
        } ?: throw PatchException("Direct stop receiver missing")
        if (guard.fields.none { it.name == "a" && it.type == state.type }
            || state.methods.none { it.name == "sessionForAlarm" && it.parameterTypes.map { p -> p.toString() } == listOf(STRING) && it.returnType == STRING })
            throw PatchException("Alarm session validation mismatch")
        val code = start.implementation ?: throw PatchException("Missing alarm start code")
        val ins = code.instructions
        val first = ins.getOrNull(0) as? TwoRegisterInstruction
        val second = ins.getOrNull(1) as? TwoRegisterInstruction
        if (first == null || second == null || ins[0].opcode != Opcode.MOVE_OBJECT_FROM16 || ins[1].opcode != Opcode.MOVE_OBJECT_FROM16
            || first.registerA != 0 || first.registerB != code.registerCount - 3
            || second.registerA != 1 || second.registerB != code.registerCount - 2)
            throw PatchException("Unexpected alarm service registers")
        val anchor = ins.withIndex().filter { (_, instruction) ->
            val field = (instruction as? ReferenceInstruction)?.reference as? FieldReference
            instruction.opcode == Opcode.IPUT_OBJECT && field != null && field.definingClass == ALARM
                && field.name == "g" && field.type == STRING
                && (instruction as? TwoRegisterInstruction)?.registerB == 0
        }.map { it.index }
        if (anchor.size != 1) throw PatchException("Alarm start anchor mismatch")
        val ready = ins.withIndex().filter { (_, instruction) ->
            val ref = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            ref != null && ref.definingClass == state.type && ref.name == "ready"
        }.map { it.index }
        if (ready.size != 1 || ready.single() >= anchor.single() ||
            ins.getOrNull(ready.single() + 1)?.opcode != Opcode.MOVE_RESULT ||
            ins.getOrNull(ready.single() + 2)?.opcode != Opcode.IF_NEZ ||
            ins.getOrNull(ready.single() + 3)?.opcode != Opcode.RETURN_VOID)
            throw PatchException("Alarm session ready guard mismatch")
        // Context and Intent copies (v0, v1) remain intact at the verified anchor.
        start.addInstructions(anchor.single() + 1, "invoke-static {v0, v1}, $BRIDGE->start($CONTEXT$INTENT)V")
        destroy.addInstructions(0, "invoke-static/range {p0 .. p0}, $BRIDGE->destroy($CONTEXT)V")
        stop.addInstructions(0, "invoke-static/range {p1 .. p1}, $BRIDGE->stopSession($STRING)V")
        if ((direct.implementation?.registerCount ?: 0) < 4) throw PatchException("Stop receiver has no scratch register")
        direct.addInstructionsWithLabels(0, """
            invoke-static/range {p2 .. p2}, $BRIDGE->allowReceiver($INTENT)Z
            move-result v0
            if-nez v0, :band_allowed
            return-void
        """, ExternalLabel("band_allowed", 0))
    }
}
