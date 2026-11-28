using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.Runtime.InteropServices;
using ZXing;
using ZXing.Common;

namespace VpnQr;

public static class QrDecoder
{
    public static string? DecodeBitmap(Bitmap bmp)
    {
        var data = bmp.LockBits(new Rectangle(0, 0, bmp.Width, bmp.Height), ImageLockMode.ReadOnly, PixelFormat.Format32bppArgb);
        try
        {
            int bytes = Math.Abs(data.Stride) * bmp.Height;
            var rgb = new byte[bytes];
            Marshal.Copy(data.Scan0, rgb, 0, bytes);
            var luminance = new RGBLuminanceSource(rgb, bmp.Width, bmp.Height, RGBLuminanceSource.BitmapFormat.RGB32);
            var binarizer = new HybridBinarizer(luminance);
            var bitmap = new BinaryBitmap(binarizer);
            var reader = new MultiFormatReader();
            reader.Hints = new System.Collections.Generic.Dictionary<DecodeHintType, object>
            {
                [DecodeHintType.TRY_HARDER] = true,
                [DecodeHintType.POSSIBLE_FORMATS] = new[] { BarcodeFormat.QR_CODE }
            };
            var result = reader.decode(bitmap);
            return result?.Text;
        }
        finally
        {
            bmp.UnlockBits(data);
        }
    }
}
