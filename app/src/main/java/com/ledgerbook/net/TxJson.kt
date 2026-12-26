package com.ledgerbook.net

import com.ledgerbook.model.Tx
import org.json.JSONArray
import org.json.JSONObject

/**
 * 账目的线上格式：自建服务器与 WebDAV 快照共用同一套字段名，
 * 换同步方式时数据不需要转换。
 */
internal fun Tx.toJson(): JSONObject = JSONObject().apply {
    put("uuid", uuid)
    put("type", type)
    put("amount", amountCents)
    put("category", category)
    put("note", note)
    put("day", day)
    put("created_at", createdAt)
    put("updated_at", updatedAt)
    put("deleted", deleted)
    put("refunded", refunded)
    put("budget_excluded", budgetExcluded)
}

internal fun JSONObject.toTx(): Tx = Tx(
    uuid = optString("uuid", ""),
    type = optInt("type", 0),
    amountCents = optLong("amount", 0),
    category = optString("category", ""),
    note = optString("note", ""),
    day = optString("day", ""),
    createdAt = optLong("created_at", 0),
    updatedAt = optLong("updated_at", 0),
    deleted = optInt("deleted", 0),
    dirty = 0,
    refunded = optBoolean("refunded", false),
    budgetExcluded = optBoolean("budget_excluded", false)
)

/** 数组转账目列表；空 uuid 的行（服务端异常数据）直接跳过。 */
internal fun JSONArray.toTxList(): List<Tx> {
    val out = ArrayList<Tx>(length())
    for (i in 0 until length()) {
        val tx = optJSONObject(i)?.toTx() ?: continue
        if (tx.uuid.isNotEmpty()) out.add(tx)
    }
    return out
}
