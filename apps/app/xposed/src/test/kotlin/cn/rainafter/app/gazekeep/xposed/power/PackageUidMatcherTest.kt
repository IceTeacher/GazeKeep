package cn.rainafter.app.gazekeep.xposed.power

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PackageUidMatcherTest {
  @Test
  fun cachesResolvedUidWithoutRepeatedLookups() {
    var lookups = 0
    val matcher = PackageUidMatcher {
      lookups++
      10_234
    }

    assertTrue(matcher.matchesOrRefresh(10_234))
    assertTrue(matcher.matchesOrRefresh(10_234))
    assertTrue(matcher.matchesCached(10_234))
    assertEquals(1, lookups)
  }

  @Test
  fun reinstallAssigningNewUidRefreshesCacheAndRejectsOldUid() {
    var currentUid: Int? = 10_234
    var lookups = 0
    val matcher = PackageUidMatcher {
      lookups++
      currentUid
    }

    assertTrue(matcher.matchesOrRefresh(10_234))
    assertEquals(1, lookups)

    // 模拟卸载重装后系统分配了新的 UID。
    currentUid = 10_235
    assertTrue(matcher.matchesOrRefresh(10_235))
    assertEquals(2, lookups)
    assertTrue(matcher.matchesCached(10_235))
    assertFalse(matcher.matchesCached(10_234))

    // 旧 UID 重新请求时，即使刷新也不应再放行。
    assertFalse(matcher.matchesOrRefresh(10_234))
  }

  @Test
  fun rejectsUnrelatedUidWithoutGrantingAccess() {
    var lookups = 0
    val matcher = PackageUidMatcher {
      lookups++
      10_234
    }

    assertTrue(matcher.matchesOrRefresh(10_234))
    assertFalse(matcher.matchesOrRefresh(10_999))
    assertFalse(matcher.matchesCached(10_999))
    assertTrue(matcher.matchesCached(10_234))
    assertEquals(2, lookups)
  }

  @Test
  fun allowsSameAppIdAcrossSecondaryUserProfile() {
    val matcher = PackageUidMatcher { 10_234 }
    assertTrue(matcher.matchesOrRefresh(10_010_234))
    assertTrue(matcher.matchesCached(10_010_234))
  }

  @Test
  fun matchesCachedNeverInvokesResolver() {
    var lookups = 0
    val matcher = PackageUidMatcher {
      lookups++
      10_234
    }

    assertFalse(matcher.matchesCached(10_234))
    assertEquals(0, lookups)
  }
}
