package dtv.mobile.platform.douyu

import android.content.Context
import android.webkit.CookieManager
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import dtv.mobile.platform.app.appForegroundState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withContext

internal class DouyuCookieStoreAndroid(
  appContext: Context,
) {
  private val prefs = appContext.getSharedPreferences("dtv_douyu", Context.MODE_PRIVATE)

  private val session = MutableStateFlow(
    DouyuCookieHeader.session(prefs.getString("cookie", null), System.currentTimeMillis()),
  )

  @OptIn(ExperimentalCoroutinesApi::class)
  val loggedIn: Flow<Boolean> = session
    .combine(appForegroundState()) { current, _ -> current }
    .transformLatest { current ->
      val now = System.currentTimeMillis()
      val valid = current != null && !current.isExpired(now)
      emit(valid)
      if (valid) {
        current.expiresAtMillis?.let { expiresAt ->
          delay(expiresAt - now)
          emit(false)
        }
      }
    }
    .distinctUntilChanged()

  fun currentSession(): DouyuSession? =
    session.value?.takeUnless { it.isExpired(System.currentTimeMillis()) }

  suspend fun save(cookieHeader: String) = withContext(Dispatchers.Main.immediate) {
    val captured = DouyuCookieHeader.session(cookieHeader, System.currentTimeMillis())
      ?: return@withContext
    prefs.edit().putString("cookie", captured.cookieHeader).apply()
    session.value = captured
  }

  suspend fun clear(rejectedSession: DouyuSession? = null) = withContext(Dispatchers.Main.immediate) {
    if (rejectedSession != null && session.value !== rejectedSession) return@withContext
    prefs.edit().remove("cookie").apply()
    session.value = null
    // 支持 MULTI_PROFILE 时只清斗鱼 Profile；不支持时 webViewCookieManager()
    // 返回的应用共享 CookieManager 同样走下面的逐域名逐字段删除，不做全量清空。
    clearWebViewCookies(webViewCookieManager())
  }

  private fun clearWebViewCookies(cookieManager: CookieManager) {
    DOUYU_COOKIE_URLS.forEach { url ->
      val names = runCatching { cookieManager.getCookie(url) }
        .getOrNull()
        .orEmpty()
        .split(';')
        .mapNotNull { segment ->
          segment.substringBefore('=', "").trim().takeIf { it.isNotEmpty() }
        }
        .toSet() + DOUYU_COOKIE_NAMES
      names.forEach { name ->
        runCatching {
          cookieManager.setCookie(url, "$name=; Max-Age=0; Path=/; Secure")
          cookieManager.setCookie(
            url,
            "$name=; Max-Age=0; Path=/; Domain=.douyu.com; Secure",
          )
        }
      }
    }
    runCatching { cookieManager.flush() }
  }

  companion object {
    /** 斗鱼登录 WebView 用独立 Profile，退出登录只清这个 CookieJar。 */
    fun webViewProfileName(): String? {
      if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return null
      return DOUYU_WEBVIEW_PROFILE
    }

    fun webViewCookieManager(): CookieManager {
      val name = webViewProfileName() ?: return CookieManager.getInstance()
      return runCatching { ProfileStore.getInstance().getOrCreateProfile(name).cookieManager }
        .getOrNull()
        ?: CookieManager.getInstance()
    }

    private const val DOUYU_WEBVIEW_PROFILE = "dtv_douyu_login"

    private val DOUYU_COOKIE_URLS = listOf(
      "https://www.douyu.com",
      "https://m.douyu.com",
      "https://passport.douyu.com",
    )

    private val DOUYU_COOKIE_NAMES = setOf(
      "acf_auth",
      "acf_jwt_token",
      "acf_uid",
      "acf_stk",
      "acf_username",
      "acf_nickname",
      "m_uid",
      "m_stk",
      "m_did",
      "m_username",
      "m_nickname",
      "dy_auth",
      "dy_did",
      "acf_did",
    )
  }
}
