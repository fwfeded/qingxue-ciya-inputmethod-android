//! 只允许相同证书或固定的旧→新轮换；不信任自报的任意祖先，也不允许回退旧密钥。
package dev.qingstudy.ime

object UpdateSigningPolicy {
    const val LEGACY = "b5c8d9d5636fa2a5dc18ce91708e3dc1d4d8e25087e1aac69b39ca005c7c220e"
    const val RELEASE = "c21c6c49908cb93319ff611fe968380dd55912171b668b9c2193452a0e6e8f80"
    const val ROTATION_SDK = 33

    fun mayDownload(current: Set<String>, next: String, sdk: Int): Boolean =
        current == setOf(next) || (sdk >= ROTATION_SDK && current == setOf(LEGACY) && next == RELEASE)

    fun accepts(current: Set<String>, incoming: Set<String>, history: List<String>, expected: String, sdk: Int): Boolean {
        if (incoming != setOf(expected)) return false
        if (current == incoming) return true
        return sdk >= ROTATION_SDK && current == setOf(LEGACY) && incoming == setOf(RELEASE) &&
            history == listOf(LEGACY, RELEASE)
    }
}
