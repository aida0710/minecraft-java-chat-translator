package com.aida0710.chattranslator

import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.chat.GuiMessage
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.Style

/**
 * 受信チャットを翻訳する。
 *  - REPLACE: 原文をまず表示し、訳文が届いたら同じ行を訳文に書き換える (順序は崩れない)。
 *             行末の [原文] / [訳] をクリックすると切り替わる。
 *  - APPEND:  原文の下に訳文を追加する。
 */
class ChatHandler(private val translator: Translator, private val isOwnMessage: (String) -> Boolean = { false }) {

    /** 切り替え用に原文と訳文を保持する。描画スレッドからのみ触る */
    private class Entry(val original: Component, val translated: Component, var current: Component)

    private val entries = object : LinkedHashMap<Int, Entry>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Entry>?) = size > MAX_ENTRIES
    }
    private var nextId = 0

    /** アクセスの書き換え (Forge / NeoForge の accesstransformer.cfg、Fabric の classtweaker) が効いていなければ (他 mod との競合など) 追加表示にフォールバックする */
    val canReplace: Boolean = runCatching {
        val cls = net.minecraft.client.gui.components.ChatComponent::class.java
        java.lang.reflect.Modifier.isPublic(cls.getDeclaredField("allMessages").modifiers) &&
            java.lang.reflect.Modifier.isPublic(cls.getDeclaredMethod("refreshTrimmedMessages").modifiers)
    }.getOrDefault(false).also { if (!it) ChatTranslator.LOGGER.warn("ChatComponent access not widened; chat REPLACE mode falls back to APPEND") }

    /**
     * @return 表示するメッセージを差し替える場合はその Component、差し替えない場合は null
     */
    fun onMessage(message: Component, isSystem: Boolean): Component? {
        val cfg = TranslatorConfig.current
        if (!cfg.chatEnabled) return null
        if (isSystem && !cfg.chatTranslateSystemMessages) return null

        val spans = ComponentSpans.of(message)
        val raw = spans.joinToString("") { it.text }
        val lines = raw.split('\n')
            .map { TextUtil.splitChatPrefix(it) }
            // 自分が翻訳して送った発言がサーバーから戻ってきたものは訳し戻さない
            .filter { (_, body) -> TextUtil.looksTranslatable(body, cfg.minLength) && !translator.isSkipped(body) && !isOwnMessage(body) }
        if (lines.isEmpty()) return null

        // 複数行メッセージは一部の行だけ書き換えると装飾が崩れるため追加表示にする
        if (cfg.chatDisplayMode == ChatDisplayMode.REPLACE && canReplace && !raw.contains('\n')) {
            val (prefix, body) = lines.single()
            val styledBody = StyledBody(original = message, spans = spans, prefixLength = prefix.length, hasDictionaryEntry = translator.dictionaries.lookup(body) != null)
            // キャッシュ済みならその場で差し替え (ちらつき無し)
            translator.cached(styledBody.source)?.let { return register(styledBody, it) }
            translator.translateChat(
                styledBody.source,
                onSuccess = { translated -> onRenderThread { replaceInChat(message, register(styledBody, translated)) } },
                onFailure = { _ -> },
            )
            return null
        }

        for ((_, body) in lines) {
            translator.translateChat(body, onSuccess = { onRenderThread { addLine(appended(it)) } }, onFailure = { _ -> })
        }
        return null
    }

    /**
     * 表示前に差し替えられないメッセージ (Fabric のプレイヤー発言) 用。
     * [onMessage] が返した差し替え後の内容を、チャット欄に載った後の同じ行へ反映する
     */
    fun replaceAfterShown(original: Component, replacement: Component) {
        // execute は描画スレッド上ではその場で動き、まだチャット欄に載っていない行を探してしまうため schedule
        Minecraft.getInstance().schedule { replaceInChat(original, replacement) }
    }

    /** [原文] / [訳] ボタンから呼ばれる */
    fun swap(id: Int): Boolean {
        val entry = entries[id] ?: return false
        val next = if (entry.current === entry.translated) entry.original.copy().append(button(id, T.tr("chat.show_translation"), T.tr("chat.show_translation.tooltip")))
        else entry.translated
        if (!replaceInChat(entry.current, next)) return false
        entry.current = next
        return true
    }

    /**
     * 1 行のメッセージを "[MVP+] Name: " の部分 (head) と本文に分けたもの。
     * 本文の色の付いた語句はタグで囲んで翻訳エンジンに渡し、訳文の対応する語句に同じ色を付ける ([StyleMarkup])。
     * 辞書の訳語は原文と完全一致で引くので、辞書にある本文はタグを付けずに訳す
     */
    private class StyledBody(val original: Component, spans: List<Span<Style>>, prefixLength: Int, hasDictionaryEntry: Boolean) {
        val head = StyleMarkup.slice(spans, 0 until prefixLength)
        private val body = StyleMarkup.slice(spans, prefixLength until spans.sumOf { it.text.length })
        /** 訳文でタグの外に出た語句と、タグが崩れたときの訳文全体に使う装飾 */
        private val base = StyleMarkup.dominant(body)
        private val markup = if (hasDictionaryEntry) null else StyleMarkup.encode(body, base)
        /** 翻訳エンジンに渡す文 */
        val source = markup?.text ?: body.joinToString("") { it.text }

        fun styled(translated: String): List<Span<Style>> {
            if (markup == null) return listOf(Span(base, translated))
            return StyleMarkup.decode(translated, markup, base) ?: listOf(Span(base, StyleMarkup.strip(translated)))
        }
    }

    private fun register(body: StyledBody, translated: String): Component {
        val id = nextId++
        val hover = HoverEvent.ShowText(T.tr("chat.original_prefix").withStyle(ChatFormatting.GRAY).append(body.original.copy()))
        // head は原文の装飾のまま残す。訳文にカーソルを合わせると原文が出る
        val component = ComponentSpans.toComponent(body.head + body.styled(translated).map { Span(it.style.withHoverEvent(hover), it.text) })
            .append(button(id, T.tr("chat.show_original"), T.tr("chat.show_original.tooltip")))
        entries[id] = Entry(body.original, component, component)
        return component
    }

    private fun button(id: Int, label: Component, tooltip: Component): Component =
        Component.literal(" ").append(label).withStyle {
            it.withColor(ChatFormatting.DARK_GRAY)
                .withClickEvent(ClickEvent.RunCommand("chattranslator swap $id"))
                .withHoverEvent(HoverEvent.ShowText(tooltip))
        }

    /** チャット履歴の中から target (同一インスタンス) を探して置き換える */
    private fun replaceInChat(target: Component, replacement: Component): Boolean {
        val chat = Minecraft.getInstance().gui.hud.chat
        val it = chat.allMessages.listIterator()
        while (it.hasNext()) {
            val msg = it.next()
            if (msg.content() === target) {
                it.set(GuiMessage(msg.addedTime(), replacement, msg.signature(), msg.source(), msg.tag()))
                chat.refreshTrimmedMessages()
                return true
            }
        }
        return false
    }

    private fun appended(translated: String): Component =
        Component.literal(" ⤷ ").withStyle(ChatFormatting.DARK_GRAY)
            .append(Component.literal(translated).withStyle(ChatFormatting.GRAY))

    /** addClientSystemMessage はどのローダーでも受信チャットのイベントを発火しないので、自分の出力を再翻訳しない */
    private fun addLine(component: Component) = Minecraft.getInstance().gui.hud.chat.addClientSystemMessage(component)

    private fun onRenderThread(block: () -> Unit) {
        val mc = Minecraft.getInstance()
        mc.execute(block)
    }

    private companion object {
        const val MAX_ENTRIES = 200
    }
}
