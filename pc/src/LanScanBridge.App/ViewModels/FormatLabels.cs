using System;

namespace LanScanBridge.App.ViewModels;

public static class FormatLabels
{
    public static string Label(string? format) => (format ?? string.Empty).Trim().ToUpperInvariant() switch
    {
        "QR_CODE" => "QR 二维码",
        "CODE_128" => "Code 128",
        "CODE_39" => "Code 39",
        "CODE_93" => "Code 93",
        "CODABAR" => "Codabar",
        "ITF" => "ITF 交叉二五码",
        "EAN_13" => "EAN-13",
        "EAN_8" => "EAN-8",
        "UPC_A" => "UPC-A",
        "UPC_E" => "UPC-E",
        "PDF_417" => "PDF417",
        "AZTEC" => "Aztec",
        "DATA_MATRIX" => "Data Matrix",
        "MANUAL" => "手动输入",
        _ => "未知类型",
    };
}
