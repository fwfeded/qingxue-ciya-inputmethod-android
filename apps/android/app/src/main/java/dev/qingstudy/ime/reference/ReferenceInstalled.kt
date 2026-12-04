//! 保存在设备上的词典、词条数量及查询开关。
package dev.qingstudy.ime

data class ReferenceInstalled(
    val id: String,
    val name: String,
    val version: String,
    val entries: Int,
    val bytes: Long,
    val sha256: String,
    val enabled: Boolean,
    val local: Boolean,
)
