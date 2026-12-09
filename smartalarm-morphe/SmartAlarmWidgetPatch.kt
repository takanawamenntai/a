package app.smartalarm.patches

import app.morphe.patcher.patch.*
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21ih
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import org.w3c.dom.Element

private const val NS = "http://schemas.android.com/apk/res/android"
private const val BASE = "nextalarmskipdisablewidget"
private fun Element.android(name: String, value: String) = setAttribute("android:$name", value)
private fun Element.id() = getAttribute("android:id").substringAfterLast('/')

val smartAlarmWidget4x2 = patch(
    name = "Smart Alarm - 4x2 Skip / OFF widget",
    description = "Expands the next alarm Skip / OFF widget to 4x2 with larger controls and text. Only this widget is changed.",
    default = false,
) {
    compatibleWith(
        Compatibility(name = "Smart Alarm", packageName = "jp.tanyu.SmartAlarm", targets = listOf(AppTarget(version = "3.1.5"))),
        Compatibility(name = "Smart Alarm (Morphe clone)", packageName = "jp.tanyu.SmartAlarm.morphe", targets = listOf(AppTarget(version = "3.1.5")))
    )
    execute {
        val method = mutableClassDefBy("Ljp/tanyu/SmartAlarm/NextAlarmSkipDisableWidget;").methods.singleOrNull {
            it.name == "onReceive" && it.parameterTypes.map { p -> p.toString() } == listOf("Landroid/content/Context;", "Landroid/content/Intent;") && it.returnType == "V"
        } ?: throw PatchException("Smart Alarm widget onReceive method not found")
        val impl = method.implementation ?: throw PatchException("No widget method body")
        val edits = mapOf(
            0x87 to Triple(5, 0x4120, 0x4188),
            0x89 to Triple(6, 0x4180, 0x41d0),
            0x8b to Triple(15, 0x4140, 0x41b0),
            0x99 to Triple(4, 0x4100, 0x4160),
            0xae to Triple(3, 0x4170, 0x41c0),
            0xb5 to Triple(4, 0x41a0, 0x4210),
        )
        var offset = 0
        val indices = mutableMapOf<Int, Pair<Int, Int>>()
        impl.instructions.forEachIndexed { index, ins ->
            edits[offset]?.let { (reg, before, after) ->
                if (ins.opcode != Opcode.CONST_HIGH16 || (ins as? OneRegisterInstruction)?.registerA != reg || (ins as? NarrowLiteralInstruction)?.narrowLiteral != (before shl 16))
                    throw PatchException("Unexpected widget size literal at code unit $offset; unsupported APK")
                indices[index] = reg to (after shl 16)
            }
            offset += ins.codeUnits
        }
        if (indices.size != edits.size) throw PatchException("Widget bytecode mismatch")
        val paths = listDecodableFiles("res/layout*/nextalarmskipdisablewidget*.xml").filter { it.substringAfterLast('/') == "$BASE.xml" || it.substringAfterLast('/').startsWith("${BASE}_layout_inner") && it.endsWith(".xml") }
        val providers = paths.filter { it.endsWith("/$BASE.xml") }
        val layouts = paths.filter { it.substringAfterLast('/').startsWith("${BASE}_layout_inner") }
        if (providers.size != 2 || layouts.size != 8) throw PatchException("Unexpected widget resources: ${providers.size} providers, ${layouts.size} layouts")
        val textSizes = mapOf("alarmText" to "24sp", "timeDisplay" to "36sp", "am_pm" to "17sp", "day" to "17sp")
        val requiredIds = textSizes.keys + setOf("skip_disable_button_layout", "skip", "disable")
        layouts.forEach { path ->
            document(path).use { doc ->
                val nodes = doc.getElementsByTagName("*")
                val ids = (0 until nodes.length).mapNotNull { (nodes.item(it) as? Element)?.id() }
                if (requiredIds.any { id -> ids.count { it == id } != 1 }) throw PatchException("Widget layout mismatch: $path")
            }
        }
        providers.forEach { path ->
            document(path).use { doc ->
                val root = doc.documentElement
                if (root.tagName != "appwidget-provider") throw PatchException("Not a widget provider: $path")
                root.android("minWidth", "250dp")
                root.android("minHeight", "110dp")
                root.android("minResizeWidth", "250dp")
                root.android("minResizeHeight", "110dp")
                root.android("resizeMode", "horizontal|vertical")
                root.android("targetCellWidth", "4")
                root.android("targetCellHeight", "2")
                root.android("maxResizeWidth", "450dp")
            }
        }
        layouts.forEach { path ->
            document(path).use { doc ->
                val nodes = doc.getElementsByTagName("*")
                for (i in 0 until nodes.length) {
                    val node = nodes.item(i) as? Element ?: continue
                    when (val id = node.id()) {
                        "skip_disable_button_layout" -> node.android("layout_width", "100dp")
                        "skip", "disable" -> {
                            node.android("layout_width", "90dp")
                            node.android("textSize", "26sp")
                        }
                        in textSizes -> node.android("textSize", textSizes.getValue(id))
                    }
                }
            }
        }
        val values = listDecodableFiles("res/values*/strings.xml")
        values.forEach { path ->
            document(path).use { doc ->
                val nodes = doc.getElementsByTagName("string")
                for (i in 0 until nodes.length) {
                    val node = nodes.item(i) as? Element ?: continue
                    if (node.getAttribute("name") == "next_alarm_skip_disable_widget")
                        node.textContent = node.textContent.replace("(2x1)", "(4x2)").replace("(2×1)", "(4×2)")
                }
            }
        }
        indices.forEach { (index, value) ->
            impl.replaceInstruction(index, BuilderInstruction21ih(Opcode.CONST_HIGH16, value.first, value.second))
        }
    }
}
