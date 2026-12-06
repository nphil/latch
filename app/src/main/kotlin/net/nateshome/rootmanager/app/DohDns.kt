package net.nateshome.rootmanager.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * The one DNS resolver of every client the app builds. With [enabled] it asks Cloudflare's
 * DNS-over-HTTPS JSON endpoint (by IP address, so the lookup needs no DNS of its own); when that
 * server cannot be reached it falls back to the system resolver instead of breaking downloads.
 */
class DohDns(
	private val endpoint: String = "https://1.1.1.1/dns-query",
	private val bootstrap: OkHttpClient = OkHttpClient.Builder()
		.connectTimeout(5, TimeUnit.SECONDS)
		.readTimeout(5, TimeUnit.SECONDS)
		.build()
) : Dns {
	@Volatile
	var enabled: Boolean = false

	override fun lookup(hostname: String): List<InetAddress> {
		if (!enabled) return Dns.SYSTEM.lookup(hostname)
		val found = try {
			query(hostname, "A") + query(hostname, "AAAA")
		} catch (_: IOException) {
			emptyList()
		}
		return found.ifEmpty { Dns.SYSTEM.lookup(hostname) }
	}

	private fun query(name: String, type: String): List<InetAddress> {
		val url = endpoint.toHttpUrl().newBuilder().addQueryParameter("name", name).addQueryParameter("type", type).build()
		val request = Request.Builder().url(url).header("Accept", "application/dns-json").build()
		bootstrap.newCall(request).execute().use { response ->
			if (!response.isSuccessful) throw IOException("DNS server answered ${response.code}")
			return parse(response.body?.string().orEmpty())
		}
	}

	companion object {
		/** Address records (type 1 and 28) of a DNS JSON answer. Anything else in it is ignored. */
		fun parse(body: String): List<InetAddress> {
			val answers = (runCatching { Json.parseToJsonElement(body).jsonObject["Answer"] }.getOrNull() as? JsonArray) ?: return emptyList()
			return answers.mapNotNull { element ->
				val row = element as? JsonObject ?: return@mapNotNull null
				val type = row["type"]?.jsonPrimitive?.int
				val data = row["data"]?.jsonPrimitive?.content
				if ((type != 1 && type != 28) || data == null || !isIpLiteral(data)) null else InetAddress.getByName(data)
			}
		}

		private fun isIpLiteral(text: String): Boolean =
			text.matches(Regex("[0-9.]+")) || text.matches(Regex("[0-9a-fA-F:]+")) && ':' in text
	}
}
