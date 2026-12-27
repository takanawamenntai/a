@file:Suppress("unused")
package app.takanawamenntai.nicoid

import app.morphe.patcher.patch.*
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private val target = Compatibility(
    name = "nicoid",
    packageName = "com.sauzask.nicoid",
    apkFileType = ApkFileType.APK,
    targets = listOf(AppTarget(version = "6.49"))
)

private object AddonPayload

private fun BytecodePatchContext.requireOfficial() {
    check(classDefByOrNull("Le/e/a/SettingsPlacement233;") != null) {
        "公式の nicoid Re を同時に選択してください。このソースは追加専用です。"
    }
}

private fun BytecodePatchContext.installAfterOfficial(name: String, prefix: String) {
    val input = checkNotNull(AddonPayload.javaClass.getResourceAsStream("/addons/$name.mpe"))
    val dex = input.buffered().use {
        com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile.fromInputStream(
            com.android.tools.smali.dexlib2.Opcodes.getDefault(), it)
    }
    val marker = "Lcom/android/tools/r8/annotations/LambdaMethod;"
    val payload = dex.classes.toList()
    check(payload.isNotEmpty() && payload.all { it.type.startsWith(prefix) || it.type == marker }) {
        "Unexpected class in the add-on helper payload"
    }
    val definitions = payload.filter { it.type != marker || classDefByOrNull(marker) == null }
    check(definitions.all { classDefByOrNull(it.type) == null }) {
        "追加機能がすでに存在します。公式版とこの追加ソースを各1つだけ選択してください。"
    }
    // Match the official patch's supported late-integration API. The official
    // inventory audit has already finished before this finalization block.
    val classes = javaClass.getMethod("getPatchClasses\$morphe_patcher").invoke(this)
    val add = classes.javaClass.getMethod("addClass\$morphe_patcher",
        com.android.tools.smali.dexlib2.iface.ClassDef::class.java)
    for (definition in definitions) add.invoke(classes, definition)
    check(definitions.all { classDefByOrNull(it.type) != null })
}

val commentListWrapping = bytecodePatch(
    name = "コメント一覧の折り返し・繰り返し省略",
    description = "公式nicoid Reに追加。全文折り返し、繰り返し自動判定、正規表現、タップ展開を設定できます。",
    default = true
) {
    compatibleWith(target)
    finalize {
        requireOfficial()
        installAfterOfficial("comments", "Le/e/a/CommentWrap")
        val adapter = mutableClassDefBy("Le/e/a/r;")
            .methods.single { it.name == "getView" }
        val instructions = checkNotNull(adapter.implementation).instructions.toList()
        val rows = instructions.withIndex().filter { (_, instruction) ->
            val ref = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            ref?.definingClass == "Le/e/a/CommentListExtras;" && ref.name == "row"
        }
        check(rows.size == 1) { "Unsupported official comment row implementation" }
        val (index, instruction) = rows.single()
        val call = instruction as FiveRegisterInstruction
        adapter.addInstructions(index + 1,
            "invoke-static {v${call.registerC}, v${call.registerD}}, Le/e/a/CommentWrap;->bindRow(Landroid/view/View;Ljava/lang/Object;)V")
        val extras = mutableClassDefBy("Le/e/a/CommentListExtras;")
        extras.methods.single { it.name == "expandComment" }.addInstructions(0,
            "invoke-static {p0}, Le/e/a/CommentWrap;->expand(Landroid/view/View;)V")
        extras.methods.single { it.name == "install" }.addInstructions(0,
            "invoke-static {p0}, Le/e/a/CommentWrap;->track(Ljava/lang/Object;)V")
        val nativeClick = mutableClassDefBy("Lcom/sauzask/nicoid/NicoidCommentListFragment\$a;")
            .methods.single { it.name == "onItemClick" }
        nativeClick.addInstructions(0, "invoke-static {p2}, Le/e/a/CommentWrap;->expand(Landroid/view/View;)V")
        for (owner in listOf("Le/e/a/SettingsPlacement233;", "Le/e/a/SettingsTools;")) {
            val methods = mutableClassDefBy(owner).methods.filter { method ->
                method.parameterTypes.firstOrNull() == "Landroid/preference/PreferenceActivity;" &&
                    (method.name == "finish" || method.name == "finishSettings")
            }
            check(methods.isNotEmpty()) { "Unsupported official settings entry point: $owner" }
            for (method in methods) {
                val returns = checkNotNull(method.implementation).instructions.toList().withIndex()
                    .filter { it.value.opcode == Opcode.RETURN_VOID }.map { it.index }
                for (at in returns.reversed()) method.addInstructions(at,
                    "invoke-static {p0}, Le/e/a/CommentWrap;->settings(Landroid/preference/PreferenceActivity;)V")
            }
        }
    }
}

private val pipManifest = rawResourcePatch {
    compatibleWith(target)
    finalize {
        val manifest = get("classes.dex").parentFile.resolve("AndroidManifest.xml")
        check(manifest.isFile) { "公式nicoid Reのリソースを先に適用してください。" }
        manifest.writeBytes(PipManifest.enable(manifest.readBytes()))
    }
}

val automaticNativePip = bytecodePatch(
    name = "Android標準PiPの自動開始",
    description = "公式nicoid Reに追加。再生中にホームへ戻ると標準PiPへ移行する設定を追加します。",
    default = true
) {
    compatibleWith(target)
    dependsOn(pipManifest)
    finalize {
        requireOfficial()
        installAfterOfficial("pip", "Le/e/a/NativePip")
        val activity = mutableClassDefBy("Lcom/sauzask/nicoid/NicoidVideoActivity;")
        val create = activity.methods.single { it.name == "onCreate" }
        val createCode = checkNotNull(create.implementation).instructions.toList()
        val superCreate = createCode.withIndex().single { (_, instruction) ->
            val ref = (instruction as? ReferenceInstruction)?.reference as? MethodReference
            instruction.opcode == Opcode.INVOKE_SUPER && ref?.name == "onCreate"
        }.index
        create.addInstructions(superCreate + 1,
            "invoke-static {p0}, Le/e/a/NativePip;->attach(Landroid/app/Activity;)V")
        activity.methods.single { it.name == "onBackPressed" }.addInstructions(0,
            "invoke-static {p0}, Le/e/a/NativePip;->disarm(Landroid/app/Activity;)V")
        val leave = activity.methods.single { it.name == "onUserLeaveHint" }
        check(checkNotNull(leave.implementation).registerCount >= 2)
        leave.addInstructionsWithLabels(0, """
            invoke-static {p0}, Le/e/a/NativePip;->leave(Landroid/app/Activity;)Z
            move-result v0
            if-eqz v0, :official_leave
            invoke-super {p0}, Landroidx/appcompat/app/AppCompatActivity;->onUserLeaveHint()V
            return-void
        """.trimIndent(), ExternalLabel("official_leave", checkNotNull(leave.implementation).instructions.first()))

        fun append(name: String, params: List<String>, registers: Int, code: String) {
            check(activity.methods.none { it.name == name && it.parameterTypes == params }) {
                "The official player already implements $name; review its PiP integration"
            }
            val method = com.android.tools.smali.dexlib2.immutable.ImmutableMethod(
                activity.type, name, params.map { com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter(it, emptySet(), null) },
                "V", com.android.tools.smali.dexlib2.AccessFlags.PUBLIC.value, emptySet(), emptySet(),
                com.android.tools.smali.dexlib2.builder.MutableMethodImplementation(registers)
            ).toMutable()
            method.addInstructions(0, code)
            activity.methods.add(method)
        }
        append("startActivityForResult", listOf("Landroid/content/Intent;", "I", "Landroid/os/Bundle;"), 4, """
            invoke-static {p0, p1}, Le/e/a/NativePip;->playerLaunch(Landroid/app/Activity;Landroid/content/Intent;)Landroid/content/Intent;
            move-result-object p1
            invoke-super {p0, p1, p2, p3}, Landroidx/appcompat/app/AppCompatActivity;->startActivityForResult(Landroid/content/Intent;ILandroid/os/Bundle;)V
            return-void
        """.trimIndent())
        append("onPictureInPictureModeChanged", listOf("Z", "Landroid/content/res/Configuration;"), 3, """
            invoke-super {p0, p1, p2}, Landroidx/appcompat/app/AppCompatActivity;->onPictureInPictureModeChanged(ZLandroid/content/res/Configuration;)V
            invoke-static {p0}, Le/e/a/NativePip;->updateLayout(Landroid/app/Activity;)V
            return-void
        """.trimIndent())
        val fragment = mutableClassDefBy("Lcom/sauzask/nicoid/NicoidVideoFragment;")
        val owner = fragment.fields.single { it.name == "A1" }
        val configuration = fragment.methods.single { it.name == "onConfigurationChanged" }
        val returns = checkNotNull(configuration.implementation).instructions.toList().withIndex()
            .filter { it.value.opcode == Opcode.RETURN_VOID }.map { it.index }
        for (at in returns.reversed()) configuration.addInstructions(at, """
            iget-object v0, p0, ${fragment.type}->A1:${owner.type}
            if-eqz v0, :pip_layout_done
            invoke-static {v0}, Le/e/a/NativePip;->updateLayout(Landroid/app/Activity;)V
            :pip_layout_done
            nop
        """.trimIndent())
        for (name in listOf("Le/e/a/SettingsPlacement233;", "Le/e/a/SettingsTools;")) {
            val methods = mutableClassDefBy(name).methods.filter {
                it.parameterTypes.firstOrNull() == "Landroid/preference/PreferenceActivity;" &&
                    (it.name == "finish" || it.name == "finishSettings")
            }
            check(methods.isNotEmpty())
            for (method in methods) {
                val points = checkNotNull(method.implementation).instructions.toList().withIndex()
                    .filter { it.value.opcode == Opcode.RETURN_VOID }.map { it.index }
                for (at in points.reversed()) method.addInstructions(at,
                    "invoke-static {p0}, Le/e/a/NativePip;->addSetting(Landroid/preference/PreferenceActivity;)V")
            }
        }
    }
}
