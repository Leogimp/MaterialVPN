using System.Drawing;
using System.Drawing.Imaging;
using VpnQr;
using ZXing;
using ZXing.QrCode;
using Xunit;

public class QrDecoderTests
{
    [Fact]
    public void DecodeRoundTrip()
    {
        var link = "vless://11111111-2222-3333-4444-555555555555@example.com:443?security=reality#X";
        var writer = new QRCodeWriter();
        var matrix = writer.encode(link, BarcodeFormat.QR_CODE, 256, 256);
        using var bmp = new Bitmap(256, 256, PixelFormat.Format24bppRgb);
        for (int y = 0; y < 256; y++)
            for (int x = 0; x < 256; x++)
                bmp.SetPixel(x, y, matrix[x, y] ? Color.Black : Color.White);
        var decoded = QrDecoder.DecodeBitmap(bmp);
        Assert.Equal(link, decoded);
    }
}
