package com.ledgerbook.ui

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.ledgerbook.data.LedgerRepo
import com.ledgerbook.model.TYPE_INCOME
import java.io.File
import java.time.LocalDate
import java.util.Locale

/**
 * 把全部账目导出成 CSV（带 BOM，Excel 双击不乱码），落到 cacheDir/exports/ 下，
 * 再交给系统分享面板，可以发到微信/文件/邮件。
 */
fun exportCsv(context: Context, repo: LedgerRepo): File {
    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
    val file = File(dir, "记账本-${LocalDate.now()}.csv")

    val sb = StringBuilder()
    sb.append("\uFEFF")
    sb.append("日期,类型,分类,金额(元),备注\r\n")
    repo.all().forEach { tx ->
        val type = if (tx.refunded) "已退款" else if (tx.type == TYPE_INCOME) "收入" else "支出"
        val amount = String.format(Locale.US, "%.2f", tx.amountCents / 100.0)
        sb.append(csvField(tx.day)).append(',')
            .append(type).append(',')
            .append(csvField(tx.category)).append(',')
            .append(amount).append(',')
            .append(csvField(tx.note)).append("\r\n")
    }
    file.writeText(sb.toString(), Charsets.UTF_8)
    return file
}

/** 把导出的文件用系统分享面板发出去。 */
fun shareCsv(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        this.type = "text/csv"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "导出账目 CSV"))
}

private fun csvField(raw: String?): String {
    val s = raw ?: ""
    return if (s.contains(',') || s.contains('"') || s.contains('\n')) {
        "\"" + s.replace("\"", "\"\"") + "\""
    } else s
}
