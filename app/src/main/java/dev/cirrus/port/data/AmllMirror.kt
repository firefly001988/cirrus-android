package dev.cirrus.port.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private const val RAW = "https://raw.githubusercontent.com/amll-dev/amll-ttml-db/refs/heads/main/"
private const val TRACK_PATH = "ncm-lyrics/{id}.ttml"
private const val INDEX_PATH = "metadata/raw-lyrics-index.jsonl"

/** Every mirror addresses the same database, never a search by track title. */
internal class AmllMirror private constructor(
    val key: String,
    val name: String,
    private val pattern: String,
    val indexUrl: String?,
    val custom: Boolean = false,
) {
    fun trackUrl(id: Long): String = pattern.replace("{id}", id.toString())

    companion object {
        const val AUTO = "auto"
        const val TEST_ID = 1901371647L

        private fun repo(key: String, name: String, root: String) =
            AmllMirror(key, name, root + TRACK_PATH, root + INDEX_PATH)

        val github = repo("github", "GitHub Raw", RAW)
        val mirrors = listOf(
            github,
            repo("ghproxy", "GH-Proxy", "https://gh-proxy.com/$RAW"),
            repo("jsdmirror", "JSDMirror", "https://cdn.jsdmirror.com/gh/amll-dev/amll-ttml-db@main/"),
            repo("dimeta", "Dimeta", "https://amll.mirror.dimeta.top/api/db/"),
            repo("gdba", "GDBA", "https://amll-ttml-db.gbclstudio.cn/"),
            AmllMirror("hub", "AMLL Hub", "https://api.amllhub.bikonoo.com/api/v1/lyrics/$TRACK_PATH", null),
        )

        /** Support a GitHub proxy prefix, a {url} template, or a direct TTML template.
         * Only a full repository proxy is also used for the metadata index. */
        fun custom(value: String): AmllMirror? {
            val input = value.trim().trimEnd('/')
            if (input.length !in 10..1024 || input.any { it.isWhitespace() || it.isISOControl() } ||
                !input.startsWith("https://", ignoreCase = true) || '#' in input || '\\' in input) return null
            val rawUrl = "{url}" in input
            val direct = "{id}" in input
            if (rawUrl && direct || '?' in input && !direct && !rawUrl) return null
            val host = input.substringAfter("://").substringBefore('/').substringBefore('?')
            if (host.isEmpty() || host.any { it in "{}@" }) return null
            val template = when {
                direct -> input
                rawUrl -> input.replace("{url}", RAW + TRACK_PATH)
                else -> "$input/$RAW$TRACK_PATH"
            }
            val example = template.replace("{id}", TEST_ID.toString())
            if ('{' in example || '}' in example) return null
            val url = example.toHttpUrlOrNull() ?: return null
            if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
            val index = if (template.endsWith(TRACK_PATH)) template.removeSuffix(TRACK_PATH) + INDEX_PATH else null
            return AmllMirror(input, url.host, template, index, custom = true)
        }
    }
}
