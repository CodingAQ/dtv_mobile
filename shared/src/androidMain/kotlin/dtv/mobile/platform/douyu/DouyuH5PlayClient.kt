package dtv.mobile.platform.douyu

import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.headers
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.appendPathSegments
import io.ktor.http.contentType
import kotlinx.serialization.json.Json

internal const val DEFAULT_DOUYU_DID = "10000000000000000000000000001501"
private const val DOUYU_USER_AGENT =
  "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/114.0.0.0 Safari/537.36 Edg/114.0.1823.43"

internal fun HttpRequestBuilder.douyuHeaders(roomId: String) {
  headers {
    set(HttpHeaders.Referrer, "https://www.douyu.com/$roomId")
    set(HttpHeaders.UserAgent, DOUYU_USER_AGENT)
  }
}

internal class DouyuH5PlayClient(
  client: HttpClient,
  private val sessionProvider: () -> DouyuSession?,
  private val onUnauthorized: suspend (DouyuSession) -> Unit,
) {
  private val client = client.config { followRedirects = false }
  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
  }

  suspend fun fetch(roomId: String, payload: String): DouyuH5PlayData {
    require(roomId.isNotEmpty() && roomId.all { it in '0'..'9' }) { "无效的斗鱼直播间编号" }
    val session = sessionProvider()
    var response = request(roomId, payload, session)
    if (session != null && response.status == HttpStatusCode.Unauthorized) {
      onUnauthorized(session)
      response = request(roomId, payload, session = null)
    }
    if (response.status.value !in 200..299) error("斗鱼取流请求失败（HTTP ${response.status.value}）")

    val result = json.decodeFromString<DouyuH5PlayResponse>(response.bodyAsText())
    if (result.error != 0) error("getH5Play error ${result.error}: ${result.msg ?: "failed"}")
    return result.data ?: error("No data field in response")
  }

  private suspend fun request(roomId: String, payload: String, session: DouyuSession?) =
    client.post("https://www.douyu.com/lapi/live/getH5Play") {
      url { appendPathSegments(roomId, encodeSlash = true) }
      contentType(ContentType.Application.FormUrlEncoded)
      douyuHeaders(roomId)
      if (session != null) {
        headers { set(HttpHeaders.Cookie, DouyuCookieHeader.sanitize(session.cookieHeader, DEFAULT_DOUYU_DID)) }
      }
      setBody(payload)
    }
}
