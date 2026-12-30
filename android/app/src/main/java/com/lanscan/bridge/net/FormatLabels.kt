package com.lanscan.bridge.net

object FormatLabels {
    fun label(format: String): String = when (format.trim().uppercase()) {
        "QR_CODE" -> "QR 二维码"
        "CODE_128" -> "Code 128"
        "CODE_39" -> "Code 39"
        "CODE_93" -> "Code 93"
        "CODABAR" -> "Codabar"
        "ITF" -> "ITF 交叉二五码"
        "EAN_13" -> "EAN-13"
        "EAN_8" -> "EAN-8"
        "UPC_A" -> "UPC-A"
        "UPC_E" -> "UPC-E"
        "PDF_417" -> "PDF417"
        "AZTEC" -> "Aztec"
        "DATA_MATRIX" -> "Data Matrix"
        "MANUAL" -> "手动输入"
        else -> "其他条码"
    }

    fun statusLabel(status: String): String = when (status) {
        "ok" -> "已键入"
        "duplicate" -> "已拦截"
        "paused" -> "已暂停"
        "error" -> "失败"
        "pending" -> "发送中"
        "unsent" -> "未送达"
        else -> status
    }
}
