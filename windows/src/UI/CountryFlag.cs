using System;
using System.Globalization;
using System.Windows;
using System.Windows.Media;

namespace MaterialVpn;

/// <summary>
/// A tiny vector flag drawn directly in OnRender from a two-letter ISO
/// country code. Windows has no flag emoji glyphs in its default fonts, so
/// every flag is painted as a simplified but recognizable composition
/// (stripes, crosses, discs). Used by the country chips on the Plans page.
/// </summary>
public sealed class CountryFlag : FrameworkElement
{
    public static readonly DependencyProperty CountryCodeProperty = DependencyProperty.Register(
        nameof(CountryCode), typeof(string), typeof(CountryFlag),
        new FrameworkPropertyMetadata("", FrameworkPropertyMetadataOptions.AffectsRender));

    public string CountryCode
    {
        get => (string)GetValue(CountryCodeProperty);
        set => SetValue(CountryCodeProperty, value);
    }

    private static Brush F(byte r, byte g, byte b)
    {
        var b2 = new SolidColorBrush(Color.FromRgb(r, g, b));
        b2.Freeze();
        return b2;
    }

    private static readonly Brush White = F(0xFF, 0xFF, 0xFF);
    private static readonly Brush Black = F(0x14, 0x14, 0x14);
    private static readonly Brush UsRed = F(0xC8, 0x10, 0x2E);
    private static readonly Brush UsBlue = F(0x23, 0x38, 0x6B);
    private static readonly Brush GbBlue = F(0x01, 0x21, 0x69);
    private static readonly Brush GbRed = F(0xC8, 0x10, 0x2E);
    private static readonly Brush DeRed = F(0xDD, 0x00, 0x00);
    private static readonly Brush DeGold = F(0xFF, 0xCE, 0x00);
    private static readonly Brush FrBlue = F(0x00, 0x55, 0xA4);
    private static readonly Brush FrRed = F(0xEF, 0x41, 0x35);
    private static readonly Brush NlRed = F(0xAE, 0x1C, 0x28);
    private static readonly Brush NlBlue = F(0x21, 0x46, 0x8B);
    private static readonly Brush PlRed = F(0xDC, 0x14, 0x3C);
    private static readonly Brush SeBlue = F(0x00, 0x6A, 0xA7);
    private static readonly Brush SeYellow = F(0xFE, 0xCB, 0x00);
    private static readonly Brush JpRed = F(0xBC, 0x00, 0x2D);
    private static readonly Brush SgRed = F(0xED, 0x29, 0x39);
    private static readonly Brush CaRed = F(0xD8, 0x06, 0x21);
    private static readonly Brush KrRed = F(0xCD, 0x2E, 0x3A);
    private static readonly Brush KrBlue = F(0x00, 0x47, 0xA0);
    private static readonly Brush ChRed = F(0xD5, 0x2B, 0x1E);
    private static readonly Brush EsRed = F(0xAA, 0x15, 0x1B);
    private static readonly Brush EsYellow = F(0xF1, 0xBF, 0x00);
    private static readonly Brush ItGreen = F(0x00, 0x92, 0x46);
    private static readonly Brush ItRed = F(0xCE, 0x2B, 0x37);
    private static readonly Brush BrGreen = F(0x00, 0x9B, 0x3A);
    private static readonly Brush BrYellow = F(0xFE, 0xDF, 0x00);
    private static readonly Brush BrBlue = F(0x00, 0x27, 0x76);
    private static readonly Brush TrRed = F(0xE3, 0x0A, 0x17);
    private static readonly Brush UaBlue = F(0x00, 0x5B, 0xBB);
    private static readonly Brush UaYellow = F(0xFF, 0xD5, 0x00);
    private static readonly Brush InOrange = F(0xFF, 0x99, 0x33);
    private static readonly Brush InGreen = F(0x13, 0x88, 0x08);
    private static readonly Brush InNavy = F(0x00, 0x00, 0x80);
    private static readonly Brush FiBlue = F(0x00, 0x35, 0x80);
    private static readonly Brush Fallback = F(0x49, 0x45, 0x4F);

    protected override void OnRender(DrawingContext dc)
    {
        double w = ActualWidth, h = ActualHeight;
        if (w <= 0 || h <= 0) return;

        var clip = new RectangleGeometry(new Rect(0, 0, w, h), 3, 3);
        clip.Freeze();
        dc.PushClip(clip);
        try
        {
            switch ((CountryCode ?? "").ToUpperInvariant())
            {
                case "US": FlagUs(dc, w, h); break;
                case "GB": FlagGb(dc, w, h); break;
                case "AU": FlagAu(dc, w, h); break;
                case "DE": Rows(dc, w, h, Black, DeRed, DeGold); break;
                case "FR": Cols(dc, w, h, FrBlue, White, FrRed); break;
                case "IT": Cols(dc, w, h, ItGreen, White, ItRed); break;
                case "NL": Rows(dc, w, h, NlRed, White, NlBlue); break;
                case "PL": Rows(dc, w, h, White, PlRed); break;
                case "UA": Rows(dc, w, h, UaBlue, UaYellow); break;
                case "SE": FlagCross(dc, w, h, SeBlue, SeYellow); break;
                case "FI": FlagCross(dc, w, h, White, FiBlue); break;
                case "JP": FlagJp(dc, w, h); break;
                case "SG": FlagSg(dc, w, h); break;
                case "CA": FlagCa(dc, w, h); break;
                case "KR": FlagKr(dc, w, h); break;
                case "CH": FlagCh(dc, w, h); break;
                case "ES": FlagEs(dc, w, h); break;
                case "BR": FlagBr(dc, w, h); break;
                case "TR": FlagTr(dc, w, h); break;
                case "IN": FlagIn(dc, w, h); break;
                default: dc.DrawRectangle(Fallback, null, new Rect(0, 0, w, h)); break;
            }
        }
        finally
        {
            dc.Pop();
        }

        // hairline border so light flags (JP, PL, FI…) stay visible on dark surfaces
        var edge = new Pen(new SolidColorBrush(Color.FromArgb(0x40, 0x00, 0x00, 0x00)), 1);
        edge.Freeze();
        dc.DrawRectangle(null, edge, new Rect(0.5, 0.5, w - 1, h - 1));
    }

    // ----- helpers -----

    private static void Rows(DrawingContext dc, double w, double h, params Brush[] bands)
    {
        double rh = h / bands.Length;
        for (int i = 0; i < bands.Length; i++)
            dc.DrawRectangle(bands[i], null, new Rect(0, i * rh, w, rh + 0.5));
    }

    private static void Cols(DrawingContext dc, double w, double h, params Brush[] bands)
    {
        double cw = w / bands.Length;
        for (int i = 0; i < bands.Length; i++)
            dc.DrawRectangle(bands[i], null, new Rect(i * cw, 0, cw + 0.5, h));
    }

    private static void Disc(DrawingContext dc, Brush b, double cx, double cy, double r) =>
        dc.DrawEllipse(b, null, new Point(cx, cy), r, r);

    private static void Poly(DrawingContext dc, Brush b, params Point[] pts)
    {
        var fig = new PathFigure { StartPoint = pts[0], IsClosed = true, IsFilled = true };
        for (int i = 1; i < pts.Length; i++) fig.Segments.Add(new LineSegment(pts[i], true));
        var geo = new PathGeometry(new[] { fig });
        geo.Freeze();
        dc.DrawGeometry(b, null, geo);
    }

    /// <summary>Nordic cross (Sweden / Finland): offset vertical bar + centered horizontal bar.</summary>
    private static void FlagCross(DrawingContext dc, double w, double h, Brush base_, Brush cross)
    {
        dc.DrawRectangle(base_, null, new Rect(0, 0, w, h));
        dc.DrawRectangle(cross, null, new Rect(w * 0.28, 0, w * 0.17, h));
        dc.DrawRectangle(cross, null, new Rect(0, h * 0.40, w, h * 0.20));
    }

    // ----- individual flags -----

    private static void FlagUs(DrawingContext dc, double w, double h)
    {
        dc.DrawRectangle(White, null, new Rect(0, 0, w, h));
        for (int i = 0; i < 13; i += 2)
            dc.DrawRectangle(UsRed, null, new Rect(0, i * h / 13.0, w, h / 13.0 + 0.5));
        dc.DrawRectangle(UsBlue, null, new Rect(0, 0, w * 0.42, h * 7 / 13.0));
    }

    private static void FlagGb(DrawingContext dc, double w, double h)
    {
        dc.DrawRectangle(GbBlue, null, new Rect(0, 0, w, h));
        var whiteDiag = new Pen(White, h * 0.28);
        var redDiag = new Pen(GbRed, h * 0.11);
        foreach (var pen in new[] { whiteDiag, redDiag })
        {
            dc.DrawLine(pen, new Point(0, 0), new Point(w, h));
            dc.DrawLine(pen, new Point(w, 0), new Point(0, h));
        }
        dc.DrawRectangle(White, null, new Rect(w / 2 - w * 0.17, 0, w * 0.34, h));
        dc.DrawRectangle(White, null, new Rect(0, h / 2 - h * 0.27, w, h * 0.54));
        dc.DrawRectangle(GbRed, null, new Rect(w / 2 - w * 0.09, 0, w * 0.18, h));
        dc.DrawRectangle(GbRed, null, new Rect(0, h / 2 - h * 0.15, w, h * 0.30));
    }

    private static void FlagAu(DrawingContext dc, double w, double h)
    {
        dc.DrawRectangle(GbBlue, null, new Rect(0, 0, w, h));
        // simplified canton: white cross
        dc.DrawRectangle(White, null, new Rect(w * 0.22, 0, w * 0.07, h * 0.5));
        dc.DrawRectangle(White, null, new Rect(0, h * 0.22, w * 0.5, h * 0.07));
        dc.DrawRectangle(GbRed, null, new Rect(w * 0.245, 0, w * 0.035, h * 0.5));
        dc.DrawRectangle(GbRed, null, new Rect(0, h * 0.238, w * 0.5, h * 0.035));
        // stars
        Disc(dc, White, w * 0.78, h * 0.22, h * 0.07);
        Disc(dc, White, w * 0.90, h * 0.50, h * 0.07);
        Disc(dc, White, w * 0.68, h * 0.55, h * 0.07);
        Disc(dc, White, w * 0.82, h * 0.82, h * 0.07);
        Disc(dc, White, w * 0.25, h * 0.78, h * 0.10);
    }

    private static void FlagJp(DrawingContext dc, double w, double h)
    {
        dc.DrawRectangle(White, null, new Rect(0, 0, w, h));
        Disc(dc, JpRed, w / 2, h / 2, h * 0.30);
    }

    private static void FlagSg(DrawingContext dc, double w, double h)
    {
        dc.DrawRectangle(White, null, new Rect(0, 0, w, h));
        dc.DrawRectangle(SgRed, null, new Rect(0, 0, w, h / 2));
        Disc(dc, White, w * 0.28, h * 0.25, h * 0.16);
    }

    private static void FlagCa(DrawingContext dc, double w, double h)
    {
        dc.DrawRectangle(White, null, new Rect(0, 0, w, h));
        dc.DrawRectangle(CaRed, null, new Rect(0, 0, w * 0.25, h));
        dc.DrawRectangle(CaRed, null, new Rect(w * 0.75, 0, w * 0.25, h));
        double cx = w / 2, cy = h / 2;
        // simplified maple leaf as a leaf-shaped polygon
        Poly(dc, CaRed,
            new Point(cx - w * 0.10, cy),
            new Point(cx - w * 0.03, cy - h * 0.22),
            new Point(cx, cy - h * 0.30),
            new Point(cx + w * 0.03, cy - h * 0.22),
            new Point(cx + w * 0.10, cy),
            new Point(cx + w * 0.05, cy + h * 0.08),
            new Point(cx + w * 0.04, cy + h * 0.26),
            new Point(cx, cy + h * 0.30),
            new Point(cx - w * 0.04, cy + h * 0.26),
            new Point(cx - w * 0.05, cy + h * 0.08));
    }

    private static void FlagKr(DrawingContext dc, double w, double h)
    {
        dc.DrawRectangle(White, null, new Rect(0, 0, w, h));
        var c = new Point(w / 2, h / 2);
        double r = h * 0.30;
        Disc(dc, KrRed, c.X, c.Y, r);
        // blue bottom half of the taegeuk: intersection of the disc with the lower rect
        var ellipse = new EllipseGeometry(c, r, r);
        var bottom = new RectangleGeometry(new Rect(c.X - r, c.Y, 2 * r, r));
        var half = new CombinedGeometry(GeometryCombineMode.Intersect, ellipse, bottom);
        half.Freeze();
        dc.DrawGeometry(KrBlue, null, half);
    }

    private static void FlagCh(DrawingContext dc, double w, double h)
    {
        dc.DrawRectangle(ChRed, null, new Rect(0, 0, w, h));
        dc.DrawRectangle(White, null, new Rect(w / 2 - h * 0.10, h / 2 - h * 0.30, h * 0.20, h * 0.60));
        dc.DrawRectangle(White, null, new Rect(w / 2 - h * 0.30, h / 2 - h * 0.10, h * 0.60, h * 0.20));
    }

    private static void FlagEs(DrawingContext dc, double w, double h)
    {
        dc.DrawRectangle(EsRed, null, new Rect(0, 0, w, h * 0.25));
        dc.DrawRectangle(EsYellow, null, new Rect(0, h * 0.25, w, h * 0.50 + 0.5));
        dc.DrawRectangle(EsRed, null, new Rect(0, h * 0.75, w, h * 0.25 + 0.5));
    }

    private static void FlagBr(DrawingContext dc, double w, double h)
    {
        dc.DrawRectangle(BrGreen, null, new Rect(0, 0, w, h));
        Poly(dc, BrYellow,
            new Point(w / 2, h * 0.12),
            new Point(w * 0.88, h / 2),
            new Point(w / 2, h * 0.88),
            new Point(w * 0.12, h / 2));
        Disc(dc, BrBlue, w / 2, h / 2, h * 0.24);
    }

    private static void FlagTr(DrawingContext dc, double w, double h)
    {
        dc.DrawRectangle(TrRed, null, new Rect(0, 0, w, h));
        double cy = h / 2;
        Disc(dc, White, w * 0.36, cy, h * 0.26);
        Disc(dc, TrRed, w * 0.43, cy, h * 0.21);
        Disc(dc, White, w * 0.62, cy, h * 0.07);
    }

    private static void FlagIn(DrawingContext dc, double w, double h)
    {
        Rows(dc, w, h, InOrange, White, InGreen);
        Disc(dc, InNavy, w / 2, h / 2, h * 0.11);
    }
}
