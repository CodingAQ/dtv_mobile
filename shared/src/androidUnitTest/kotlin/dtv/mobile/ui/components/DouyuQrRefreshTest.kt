package dtv.mobile.ui.components

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class DouyuQrRefreshTest {
  @Test
  fun refreshWaitsForNewCanvas() = runBlocking {
    val canvases = listOf("expired", null, "fresh").iterator()

    val result = awaitDouyuQrDataUrl("expired") { canvases.next() }

    assertEquals("fresh", result)
  }
}
