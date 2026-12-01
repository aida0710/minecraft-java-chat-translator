package com.aida0710.chattranslator

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import java.util.Optional

/** Component と、同じ装飾の区間の列 ([Span]) を相互に変換する */
object ComponentSpans {
    /**
     * Component を (スタイル, 文字列) の列に平坦化する。文字列中の § 書式コードもスタイルに変換する。
     * § の扱いはゲームの描画と同じ: コードの効果はその文字列の中だけで、知らないコードと末尾の § は表示しない
     */
    fun of(component: Component): List<Span<Style>> {
        val spans = mutableListOf<Span<Style>>()
        component.visit<Unit>({ style, contents ->
            var current = style
            val text = StringBuilder()
            var i = 0
            while (i < contents.length) {
                val c = contents[i]
                if (c != '§') {
                    text.append(c)
                    i++
                    continue
                }
                val format = contents.getOrNull(i + 1)?.let { ChatFormatting.getByCode(it) }
                if (format != null) {
                    if (text.isNotEmpty()) { spans += Span(current, text.toString()); text.clear() }
                    current = if (format == ChatFormatting.RESET) style else current.applyLegacyFormat(format)
                }
                i += 2
            }
            if (text.isNotEmpty()) spans += Span(current, text.toString())
            Optional.empty()
        }, Style.EMPTY)
        return spans
    }

    fun toComponent(spans: List<Span<Style>>): MutableComponent {
        val root = Component.empty()
        for (span in spans) if (span.text.isNotEmpty()) root.append(Component.literal(span.text).withStyle(span.style))
        return root
    }
}
