package dtv.mobile.platform.douyu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.io.encoding.Base64

class DouyuCookieHeaderTest {
  @Test
  fun sanitizeKeepsOnlyDesktopH5FieldsAndRewritesDid() {
    val raw = listOf(
      "dy_auth=web-session",
      "acf_auth=A",
      "acf_jwt_token=J",
      "acf_uid=42",
      "acf_did=old-browser-did",
      "m_uid=43",
      "m_stk=S",
      "dy_did=old-browser-did",
      "LTP0=renewal-secret",
    ).joinToString("; ")

    val result = DouyuCookieHeader.parse(DouyuCookieHeader.sanitize(raw, "fixed-did"))

    assertEquals("A", result["acf_auth"])
    assertEquals("J", result["acf_jwt_token"])
    assertEquals("42", result["acf_uid"])
    assertEquals("fixed-did", result["dy_did"])
    assertEquals("fixed-did", result["acf_did"])
    assertFalse(result.containsKey("dy_auth"))
    assertFalse(result.containsKey("LTP0"))
    assertFalse(result.containsKey("m_uid"))
    assertFalse(result.containsKey("m_stk"))
  }

  @Test
  fun sanitizeWithoutDidLeavesDeviceFieldsOut() {
    val raw = "acf_auth=A; acf_jwt_token=J; acf_did=browser"

    val result = DouyuCookieHeader.parse(DouyuCookieHeader.sanitize(raw))

    assertEquals("A", result["acf_auth"])
    assertFalse(result.containsKey("acf_did"))
    assertFalse(result.containsKey("dy_did"))
  }

  @Test
  fun createsSessionOnlyWithBothDesktopTokens() {
    assertNotNull(DouyuCookieHeader.session("acf_auth=A; acf_jwt_token=J", nowMillis = 0))
    assertNull(DouyuCookieHeader.session("acf_auth=A", nowMillis = 0))
    assertNull(DouyuCookieHeader.session("m_uid=42; m_stk=S", nowMillis = 0))
    assertNull(DouyuCookieHeader.session("dy_auth=web", nowMillis = 0))
    assertNull(DouyuCookieHeader.session(null, nowMillis = 0))
  }

  @Test
  fun rejectsStoredSessionAtJwtExpiry() {
    val payload = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
      .encode("""{"exp":1700000000}""".encodeToByteArray())
    val header = "acf_auth=A; acf_jwt_token=h.$payload.s; LTP0=unused"
    val expiry = 1_700_000_000_000L

    val session = assertNotNull(DouyuCookieHeader.session(header, nowMillis = expiry - 1))
    assertEquals(expiry, session.expiresAtMillis)
    assertEquals("acf_auth=A; acf_jwt_token=h.$payload.s", session.cookieHeader)
    assertNull(DouyuCookieHeader.session(header, nowMillis = expiry))
  }
}
