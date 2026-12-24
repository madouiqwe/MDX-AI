package com.mdx.server

import java.io.File

/**
 * Minimal .env loader for running the server on a laptop:
 * environment variables win, then values from a `.env` file next to the process
 * (or next to the server folder when started with `gradlew -p server run`).
 * The file is never committed (see server/.gitignore).
 */
object DotEnv {
    private val values: Map<String, String> by lazy { read() }

    fun get(name: String): String? =
        System.getenv(name)?.takeIf { it.isNotBlank() } ?: values[name]

    private fun read(): Map<String, String> {
        val candidates = listOf(File(".env"), File("server/.env"))
        val file = candidates.firstOrNull { it.isFile } ?: return emptyMap()
        return runCatching {
            file.readLines(Charsets.UTF_8).mapNotNull { raw ->
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) return@mapNotNull null
                val eq = line.indexOf('=')
                if (eq <= 0) return@mapNotNull null
                val key = line.substring(0, eq).trim()
                var value = line.substring(eq + 1).trim()
                if (value.length >= 2 &&
                    ((value.startsWith("\"") && value.endsWith("\"")) ||
                        (value.startsWith("'") && value.endsWith("'")))
                ) {
                    value = value.substring(1, value.length - 1)
                }
                if (key.isEmpty()) null else key to value
            }.toMap()
        }.getOrElse { emptyMap() }
    }
}
