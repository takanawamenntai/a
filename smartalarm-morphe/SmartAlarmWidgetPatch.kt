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

val smartAlarmWidget2x2 = patch(
    name = "Smart Alarm - 2x2 Skip / OFF widget",
    description = "Expands the next alarm Skip / OFF widget to 2x2 with alarm information above two side-by-side controls. Only this widget is changed.",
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
            0x87 to Triple(5, 0x4120, 0x4140),
            0x89 to Triple(6, 0x4180, 0x4180),
            0x8b to Triple(15, 0x4140, 0x4140),
            0x99 to Triple(4, 0x4100, 0x4120),
            0xae to Triple(3, 0x4170, 0x4180),
            0xb5 to Triple(4, 0x41a0, 0x41e0),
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
        val textSizes = mapOf("alarmText" to "16sp", "timeDisplay" to "28sp", "am_pm" to "12sp", "day" to "12sp")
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
                root.android("minWidth", "110dp")
                root.android("minHeight", "110dp")
                root.android("minResizeWidth", "110dp")
                root.android("minResizeHeight", "110dp")
                root.android("resizeMode", "horizontal|vertical")
                root.android("targetCellWidth", "2")
                root.android("targetCellHeight", "2")
                root.android("maxResizeWidth", "320dp")
            }
        }
        layouts.forEach { path ->
            document(path).use { doc ->
                val root = doc.documentElement
                val nodes = doc.getElementsByTagName("*")
                val buttonRow = (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
                    .single { it.id() == "skip_disable_button_layout" }
                val info = (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
                    .single { it.id() == "alarmText" }.parentNode as Element
                if (buttonRow.parentNode != root || info.parentNode != root)
                    throw PatchException("Unexpected widget layout hierarchy: $path")
                root.android("orientation", "vertical")
                root.android("layout_marginLeft", "3dp")
                root.android("layout_marginRight", "3dp")
                root.android("gravity", "center")
                info.android("layout_width", "match_parent")
                info.android("layout_height", "wrap_content")
                info.android("layout_marginLeft", "0dp")
                info.android("gravity", "center")
                root.appendChild(buttonRow)
                buttonRow.android("orientation", "horizontal")
                buttonRow.android("layout_height", "0dp")
                buttonRow.android("layout_weight", "1")
                buttonRow.android("paddingTop", "3dp")
                buttonRow.android("paddingBottom", "3dp")
                buttonRow.android("gravity", "center")
                val children = buttonRow.childNodes
                for (j in 0 until children.length) {
                    val child = children.item(j) as? Element ?: continue
                    if (child.tagName != "Button") {
                        child.android("layout_width", "3dp")
                        child.android("layout_height", "1dp")
                        child.android("paddingBottom", "0dp")
                    }
                }
                for (i in 0 until nodes.length) {
                    val node = nodes.item(i) as? Element ?: continue
                    when (val id = node.id()) {
                        "skip_disable_button_layout" -> node.android("layout_width", "match_parent")
                        "skip", "disable" -> {
                            node.android("layout_width", "0dp")
                            node.android("layout_height", "match_parent")
                            node.android("layout_marginRight", "0dp")
                            node.android("layout_weight", "1")
                            node.android("textSize", "16sp")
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
                        node.textContent = node.textContent.replace("(2x1)", "(2x2)").replace("(2×1)", "(2×2)")
                }
            }
        }
        indices.forEach { (index, value) ->
            impl.replaceInstruction(index, BuilderInstruction21ih(Opcode.CONST_HIGH16, value.first, value.second))
        }
    }
}


// Identity patches are intentionally independent of the widget patch.
private fun launcherEntries(root: Element): List<Element> {
    val apps = root.getElementsByTagName("application")
    if (apps.length != 1) throw PatchException("Expected one application element")
    val app = apps.item(0) as Element
    val result = mutableListOf(app)
    for (i in 0 until app.childNodes.length) {
        val child = app.childNodes.item(i) as? Element ?: continue
        val main = child.tagName == "activity" &&
            child.getAttribute("android:name").endsWith(".SmartAlarmActivity")
        val alias = child.tagName == "activity-alias" &&
            child.getAttribute("android:targetActivity").endsWith(".SmartAlarmActivity")
        if (main || alias) result.add(child)
    }
    if (result.size < 2) throw PatchException("Smart Alarm launcher entries not found")
    return result
}

val smartAlarmChangeName = patch(
    name = "Smart Alarm - Change app name",
    description = "ホーム画面とアプリ情報に表示するアプリ名を変更します。パッケージ名とアラームの設定は変更しません。",
    default = false,
) {
    compatibleWith(
        Compatibility(name = "Smart Alarm", packageName = "jp.tanyu.SmartAlarm", targets = listOf(AppTarget(version = "3.1.5"))),
        Compatibility(name = "Smart Alarm (Morphe clone)", packageName = "jp.tanyu.SmartAlarm.morphe", targets = listOf(AppTarget(version = "3.1.5")))
    )
    val label by stringOption(
        key = "appName",
        default = "スマートアラーム改",
        title = "アプリ名",
        description = "任意の表示名を入力してください。",
        required = true,
        validator = { value -> value != null && value.isNotBlank() && value.length <= 40 && !value.trimStart().startsWith("@") && !value.trimStart().startsWith("?") }
    )
    execute {
        val selected = label?.trim() ?: throw PatchException("App name is required")
        document("AndroidManifest.xml").use { doc ->
            launcherEntries(doc.documentElement).forEach { it.android("label", selected) }
        }
    }
}

val smartAlarmChangeIcon = patch(
    name = "Smart Alarm - Change app icon",
    description = "元のアイコンと作成済みの8種類から選択します。紫のガラス時計が初期値です。",
    default = false,
) {
    compatibleWith(
        Compatibility(name = "Smart Alarm", packageName = "jp.tanyu.SmartAlarm", targets = listOf(AppTarget(version = "3.1.5"))),
        Compatibility(name = "Smart Alarm (Morphe clone)", packageName = "jp.tanyu.SmartAlarm.morphe", targets = listOf(AppTarget(version = "3.1.5")))
    )
    val icon by stringOption(
        key = "appIcon",
        default = "purple",
        title = "アイコン (9種類)",
        description = "紫を初期値とし、元のアイコンも選べます。",
        values = linkedMapOf(
            "0. 元のアイコン" to "original",
            "1. 青・光沢" to "blue_gloss",
            "2. 紺・ガラス" to "navy_glass",
            "3. 青・電波マーク" to "blue_signal",
            "4. 黒・シアン発光" to "cyan_neon",
            "5. 青・シンプル" to "blue_flat",
            "6. サイバー時計" to "cyber",
            "7. オレンジ・笑顔" to "orange",
            "8. 紫・ガラス時計" to "purple",
        ),
        required = true,
        validator = { value -> value != null && (value == "original" || smartAlarmIconData.containsKey(value)) }
    )
    execute {
        val selected = icon ?: throw PatchException("Icon choice is required")
        if (selected != "original") {
            val encoded = smartAlarmIconData[selected] ?: throw PatchException("Unknown icon choice")
            val bytes = java.util.Base64.getDecoder().decode(encoded)
            val dest = resourceFile("res/mipmap-nodpi/smartalarm_custom_icon.webp", false)
            dest.parentFile.mkdirs()
            dest.writeBytes(bytes)
            document("AndroidManifest.xml").use { doc ->
                launcherEntries(doc.documentElement).forEach {
                    it.android("icon", "@mipmap/smartalarm_custom_icon")
                    if (it.tagName == "application" || it.hasAttribute("android:roundIcon"))
                        it.android("roundIcon", "@mipmap/smartalarm_custom_icon")
                }
            }
        }
    }
}
