package dtv.mobile.platform.douyu

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class DouyuH5PlayClientTest {
  private val session = DouyuSession("acf_auth=A; acf_jwt_token=J", expiresAtMillis = null)

  @Test
  fun unauthorizedRequestInvalidatesItsSessionAndRetriesAnonymously() = runBlocking {
    val requests = mutableListOf<Request>()
    val transport = transport { request ->
      requests += request
      if (requests.size == 1) {
        response(request, 401)
      } else {
        response(request, 200, """{"error":0,"data":{"rate":4}}""")
      }
    }
    try {
      var rejectedSession: DouyuSession? = null
      val client = DouyuH5PlayClient(transport, { session }) { rejectedSession = it }

      assertEquals(4, client.fetch("123", "rate=0").rate)
      assertSame(session, rejectedSession)
      assertEquals(2, requests.size)
      assertEquals("https://www.douyu.com/lapi/live/getH5Play/123", requests.first().url.toString())
      val cookie = DouyuCookieHeader.parse(requests.first().header("Cookie"))
      assertEquals("A", cookie["acf_auth"])
      assertEquals(DEFAULT_DOUYU_DID, cookie["acf_did"])
      assertNull(requests.last().header("Cookie"))
    } finally {
      transport.close()
    }
  }

  @Test
  fun redirectsAndForbiddenResponsesKeepSessionAndStopTheRequest() = runBlocking {
    for (status in listOf(302, 403)) {
      val hosts = mutableListOf<String>()
      val transport = transport { request ->
        hosts += request.url.host
        response(request, status).newBuilder()
          .header("Location", "https://example.invalid")
          .build()
      }
      try {
        val client = DouyuH5PlayClient(transport, { session }) { error("Session must be kept") }

        val failure = assertFailsWith<IllegalStateException> { client.fetch("123", "rate=0") }

        assertEquals("斗鱼取流请求失败（HTTP $status）", failure.message)
        assertEquals(listOf("www.douyu.com"), hosts)
      } finally {
        transport.close()
      }
    }
  }

  private fun transport(respond: (Request) -> Response): HttpClient = HttpClient(OkHttp) {
    engine { addInterceptor { chain -> respond(chain.request()) } }
  }

  private fun response(request: Request, status: Int, body: String = ""): Response =
    Response.Builder()
      .request(request)
      .protocol(Protocol.HTTP_1_1)
      .code(status)
      .message("Test response")
      .body(body.toResponseBody())
      .build()
}
