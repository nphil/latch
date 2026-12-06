/*
 * Copyright 2023 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Ported from the KernelSU manager's MimeUtil.java (https://github.com/tiann/KernelSU), itself
 * derived from AndroidX WebKit. Adapted for this app (Kotlin, text types get a charset).
 */
package net.nateshome.rootmanager.feature.webui

import java.net.URLConnection

object MimeTypes {
    const val DEFAULT = "text/plain"

    /** MIME type from the file name, as Chromium maps it; [DEFAULT] when unknown. */
    fun guess(fileName: String): String = URLConnection.guessContentTypeFromName(fileName) ?: hardcoded(fileName) ?: DEFAULT

    /** Like [guess] but null when the extension is unknown. */
    fun guessOrNull(fileName: String): String? = URLConnection.guessContentTypeFromName(fileName) ?: hardcoded(fileName)

    /** Charset to declare for [mime]: UTF-8 for text-like types, none for binary. */
    fun encodingFor(mime: String): String? = when {
        mime.startsWith("text/") -> "utf-8"
        mime in textLike -> "utf-8"
        else -> null
    }

    private val textLike = setOf("application/javascript", "application/json", "application/xhtml+xml", "image/svg+xml")

    // Keep in sync with Chromium's net/base/mime_util.cc.
    private fun hardcoded(fileName: String): String? {
        val dot = fileName.lastIndexOf('.')
        if (dot == -1) return null
        return when (fileName.substring(dot + 1).lowercase()) {
            "webm" -> "video/webm"
            "mpeg", "mpg" -> "video/mpeg"
            "mp3" -> "audio/mpeg"
            "wasm" -> "application/wasm"
            "xhtml", "xht", "xhtm" -> "application/xhtml+xml"
            "flac" -> "audio/flac"
            "ogg", "oga", "opus" -> "audio/ogg"
            "wav" -> "audio/wav"
            "m4a" -> "audio/x-m4a"
            "gif" -> "image/gif"
            "jpeg", "jpg", "jfif", "pjpeg", "pjp" -> "image/jpeg"
            "png" -> "image/png"
            "apng" -> "image/apng"
            "svg", "svgz" -> "image/svg+xml"
            "webp" -> "image/webp"
            "mht", "mhtml" -> "multipart/related"
            "css" -> "text/css"
            "html", "htm", "shtml", "shtm", "ehtml" -> "text/html"
            "js", "mjs", "cjs" -> "application/javascript"
            "xml" -> "text/xml"
            "mp4", "m4v" -> "video/mp4"
            "ogv", "ogm" -> "video/ogg"
            "ico" -> "image/x-icon"
            "woff" -> "application/font-woff"
            "woff2" -> "font/woff2"
            "ttf" -> "font/ttf"
            "otf" -> "font/otf"
            "gz", "tgz" -> "application/gzip"
            "json" -> "application/json"
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            "bmp" -> "image/bmp"
            "tiff", "tif" -> "image/tiff"
            else -> null
        }
    }
}
