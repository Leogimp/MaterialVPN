using System;
using System.Collections.Generic;
using System.Linq;
using System.Windows;
using System.Windows.Media;

namespace MaterialVpn;

/// <summary>
/// Material Design 3 expressive shape library for the connect orb.
/// Every shape is built inside a 100×100 design box (y pointing down) and
/// normalized so its largest dimension is 100; the orb renders each one with
/// Stretch=Uniform, so shapes keep their own aspect ratios like the M3 shape
/// picker. A random (non-repeating) shape is picked on every press and the
/// orb spins + pulses between them (MainWindow.MorphOrb).
/// </summary>
public static class OrbShapes
{
    private readonly record struct P(double X, double Y)
    {
        public static implicit operator Point(P p) => new(p.X, p.Y);
    }

    private static readonly List<(Geometry Shape, double Weight)> Entries = BuildEntries();

    /// <summary>The full shape set, ordered roughly from simplest to spikiest.</summary>
    public static IReadOnlyList<Geometry> All { get; } = Entries.Select(e => e.Shape).ToArray();

    /// <summary>
    /// Per-shape display weight (>1 = render larger). Shapes whose mass is eaten
    /// away by cutouts (spikes, scallops, concave dips) get a factor above 1 so
    /// they feel the same visual weight as the plain convex shapes at weight 1.
    /// </summary>
    public static IReadOnlyList<double> Weights { get; } = Entries.Select(e => e.Weight).ToArray();

    /// <summary>A random index different from <paramref name="current"/> (no repeats).</summary>
    public static int NextIndex(int current)
    {
        int next;
        do { next = Random.Shared.Next(All.Count); }
        while (All.Count > 1 && next == current);
        return next;
    }

    private static List<(Geometry Shape, double Weight)> BuildEntries() => new()
    {
        // Only two-axis-symmetric shapes: the centered orb glyph stays
        // visually centered inside every silhouette the orb can take.
        (Circle(), 1.00),                                            // Circle
        (RoundedRect(24), 1.00),                                     // Square
        (Oval(), 1.00),                                              // Oval
        (RoundedRect(48), 1.00),                                     // Pill
        (RoundedPolygon(12, new P(50,3), new P(97,50), new P(50,97), new P(3,50)), 1.00), // Diamond
        (RoundedPolygon(12, new P(26,6), new P(74,6), new P(97,50), new P(74,94), new P(26,94), new P(3,50)), 1.00), // Clamshell
        (Cookie(4, 0.35, 45), 1.05),                                 // 4-sided cookie
        (Cookie(6, 0.30, 30), 1.05),                                 // 6-sided cookie
        (Cookie(8, 0.28, 22.5), 1.05),                               // Sunny
        (Cookie(8, 0.45, 22.5), 1.08),                               // Very sunny
        (Cookie(4, -0.60, 45), 1.10),                                // 4-leaf clover
        (Cookie(8, -0.35, 0), 1.08),                                 // 8-leaf clover
        (StarPolygon(8, 0.55, 0), 1.12),                             // Burst
        (StarPolygon(8, 0.62, 6), 1.10),                             // Soft burst
        (StarPolygon(10, 0.50, 4), 1.10),                            // Soft boom
        (Cookie(6, 0.52, 0), 1.06),                                  // Flower
        (Cookie(4, 0.55, 0), 1.06),                                  // Puffy diamond
    };

    // ---------- simple primitives ----------

    private static Geometry Circle() => Norm(new EllipseGeometry(new Rect(0, 0, 100, 100)));

    private static Geometry Oval() => Norm(new EllipseGeometry(new Point(50, 50), 37, 50));

    private static Geometry RoundedRect(double radius) =>
        Norm(new RectangleGeometry(new Rect(2, 2, 96, 96), radius, radius));

    // ---------- parametric families ----------

    /// <summary>Rounded polygon: quadratic rounding at every corner.</summary>
    private static Geometry RoundedPolygon(double radius, params P[] pts)
    {
        int n = pts.Length;
        Point At(int i) => (Point)pts[(i + n) % n];

        // per-corner rounding, clamped to half the shorter adjacent edge
        var entries = new Point[n];
        var exits = new Point[n];
        for (int i = 0; i < n; i++)
        {
            var p = At(i);
            var prev = At(i - 1);
            var next = At(i + 1);
            double lenPrev = Dist(p, prev), lenNext = Dist(p, next);
            double r = Math.Min(radius, Math.Min(lenPrev, lenNext) / 2);
            entries[i] = Lerp(p, prev, r / lenPrev);
            exits[i] = Lerp(p, next, r / lenNext);
        }

        var fig = new PathFigure { StartPoint = exits[0], IsClosed = true, IsFilled = true };
        for (int i = 1; i < n; i++)
        {
            fig.Segments.Add(new LineSegment(entries[i], true));
            fig.Segments.Add(new QuadraticBezierSegment(At(i), exits[i], true));
        }
        fig.Segments.Add(new LineSegment(entries[0], true));
        fig.Segments.Add(new QuadraticBezierSegment(At(0), exits[0], true));
        return Norm(new PathGeometry(new[] { fig }));
    }

    /// <summary>
    /// n-lobed cookie/clover/flower: vertices on a circle, each edge replaced by a
    /// quadratic bezier whose control sits at radius * (1 + bulge). Positive bulge
    /// puffs the edges outward (cookies, flower), negative pulls them in (clovers).
    /// Vertices are rounded so the lobes stay smooth through the morph.
    /// </summary>
    private static Geometry Cookie(int lobes, double bulge, double rotationDeg)
    {
        const double r = 44, rounding = 6;

        Point Vertex(double k)
        {
            double a = (rotationDeg - 90 + k * 360.0 / lobes) * Math.PI / 180;
            return new Point(50 + r * Math.Cos(a), 50 + r * Math.Sin(a));
        }

        // control of the bulged edge leaving vertex k toward vertex k+1
        Point EdgeControl(double k)
        {
            double mid = (rotationDeg - 90 + (k + 0.5) * 360.0 / lobes) * Math.PI / 180;
            return new Point(50 + r * (1 + bulge) * Math.Cos(mid), 50 + r * (1 + bulge) * Math.Sin(mid));
        }

        // corner points at vertex k: where the incoming edge hands off to the
        // rounding arc, and where the outgoing edge starts (along its tangents)
        Point Entry(double k) => Offset(Vertex(k), EdgeControl(k - 1), rounding);
        Point Exit(double k) => Offset(Vertex(k), EdgeControl(k), rounding);

        var fig = new PathFigure { StartPoint = Exit(0), IsClosed = true, IsFilled = true };
        for (int k = 0; k < lobes; k++)
        {
            // bulged edge, cut short at the rounded corner
            fig.Segments.Add(new QuadraticBezierSegment(EdgeControl(k), Entry(k + 1), true));
            // rounded corner at the vertex
            fig.Segments.Add(new QuadraticBezierSegment(Vertex(k + 1), Exit(k + 1), true));
        }
        return Norm(new PathGeometry(new[] { fig }));
    }

    /// <summary>n-pointed star (burst / boom); a small rounding softens the points.</summary>
    private static Geometry StarPolygon(int points, double innerRatio, double rounding)
    {
        const double rOuter = 46;
        double rInner = 46 * innerRatio;
        var pts = new P[points * 2];
        for (int k = 0; k < points * 2; k++)
        {
            double r = k % 2 == 0 ? rOuter : rInner;
            double a = (-90 + k * 180.0 / points) * Math.PI / 180;
            pts[k] = new P(50 + r * Math.Cos(a), 50 + r * Math.Sin(a));
        }
        return RoundedPolygon(rounding, pts);
    }

    // ---------- helpers ----------

    private static double Dist(Point a, Point b) =>
        Math.Sqrt((a.X - b.X) * (a.X - b.X) + (a.Y - b.Y) * (a.Y - b.Y));

    private static Point Lerp(Point a, Point b, double t) =>
        new(a.X + (b.X - a.X) * t, a.Y + (b.Y - a.Y) * t);

    /// <summary>Point `d` units from `p` in the direction of `toward`.</summary>
    private static Point Offset(Point p, Point toward, double d)
    {
        double len = Dist(p, toward);
        return len < 1e-9 ? p : Lerp(p, toward, d / len);
    }

    /// <summary>Scale/center the geometry so its largest dimension is exactly 100.</summary>
    private static Geometry Norm(Geometry g)
    {
        var b = g.Bounds;
        if (b.Width > 0 && b.Height > 0)
        {
            double s = 100.0 / Math.Max(b.Width, b.Height);
            var m = new Matrix();
            m.Translate(50 - (b.X + b.Width / 2), 50 - (b.Y + b.Height / 2));
            m.Scale(s, s);
            m.Translate(50, 50);
            g = g.Clone();
            g.Transform = new MatrixTransform(m);
        }
        g.Freeze();
        return g;
    }
}
