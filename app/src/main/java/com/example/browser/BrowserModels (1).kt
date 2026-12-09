package com.example.browser

data class BrowserState(
    val visible: Boolean = false,
    val url: String = "",
    val title: String = "",
    val loading: Boolean = false,
    /** True while the AI agent is driving the page. */
    val agentControlled: Boolean = false,
    val canGoBack: Boolean = false
)

data class PageElement(
    val index: Int,
    val tag: String,
    val type: String,
    val label: String,
    /** Password / card / OTP style field: Jarvis must never type into these. */
    val sensitive: Boolean,
    val href: String
) {
    val isTextInput: Boolean
        get() = tag == "textarea" || tag == "select" ||
            (tag == "input" && type !in setOf("button", "submit", "checkbox", "radio", "image", "file", "reset"))

    fun describe(): String = buildString {
        append('[').append(index).append("] ").append(tag)
        if (type.isNotEmpty() && tag == "input") append('(').append(type).append(')')
        if (label.isNotEmpty()) append(" \"").append(label).append('"')
        if (sensitive) append(" <SENSITIVE: never fill>")
        if (href.isNotEmpty() && tag == "a") append(" -> ").append(href.take(90))
    }
}

data class PageSnapshot(
    val url: String,
    val title: String,
    val text: String,
    val elements: List<PageElement>
) {
    fun toObservation(): String = buildString {
        append("URL: ").append(url).append('\n')
        append("TITLE: ").append(title).append('\n')
        append("VISIBLE TEXT:\n").append(text.take(2500)).append("\n\n")
        append("INTERACTIVE ELEMENTS (use the number in [ ]):\n")
        if (elements.isEmpty()) append("(none)\n")
        elements.take(45).forEach { append(it.describe()).append('\n') }
    }
}
