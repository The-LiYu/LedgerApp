package com.ledgerbook.net

import com.ledgerbook.model.Tx
import org.json.JSONObject

/**
 * 账目的线上格式：内置服务器、自建服务器、WebDAV 快照三处共用同一套字段名，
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
    dirty = 0
)
