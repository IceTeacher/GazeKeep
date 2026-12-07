package cn.rainafter.app.gazekeep.xposed.power

/**
 * 匹配宿主应用 UID（跨多用户取 `appId`），在未知 UID 接入时刷新缓存以兼容卸载重装后的 UID 变更。
 */
internal class PackageUidMatcher(private val resolveUid: () -> Int?) {
  @Volatile private var cachedUid: Int? = null

  fun matchesCached(uid: Int): Boolean {
    val known = cachedUid ?: return false
    return appId(uid) == appId(known)
  }

  fun matchesOrRefresh(uid: Int): Boolean {
    val current = cachedUid
    if (current != null && appId(uid) == appId(current)) {
      return true
    }
    val refreshed = runCatching { resolveUid() }.getOrNull()
    cachedUid = refreshed
    return refreshed != null && appId(uid) == appId(refreshed)
  }

  private fun appId(uid: Int): Int = uid % USER_RANGE

  private companion object {
    const val USER_RANGE = 100_000
  }
}
