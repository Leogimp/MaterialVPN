using System;
using System.Windows;
using System.Windows.Controls;

namespace MaterialVpn;

/// <summary>
/// Lays out the subscription pills like the Android config bar: each pill keeps
/// its content width up to a cap of roughly one third of the bar, the remaining
/// space is distributed proportionally so the subscriptions decide the full bar
/// width, and once the capped widths no longer fit the row keeps those widths so
/// the surrounding ScrollViewer can scroll horizontally.
/// </summary>
public sealed class SubscriptionBarPanel : Panel
{
    public static readonly DependencyProperty SpacingProperty = DependencyProperty.Register(
        nameof(Spacing),
        typeof(double),
        typeof(SubscriptionBarPanel),
        new FrameworkPropertyMetadata(4.0, FrameworkPropertyMetadataOptions.AffectsMeasure));

    /// <summary>
    /// Width of the visible scroll area. The surrounding ScrollViewer measures
    /// its content with an infinite width (so it can scroll), so the panel
    /// cannot infer the viewport from the measure constraint alone.
    /// </summary>
    public static readonly DependencyProperty ViewportWidthProperty = DependencyProperty.Register(
        nameof(ViewportWidth),
        typeof(double),
        typeof(SubscriptionBarPanel),
        new FrameworkPropertyMetadata(0.0, FrameworkPropertyMetadataOptions.AffectsMeasure));

    private double[] _widths = Array.Empty<double>();

    public double Spacing
    {
        get => (double)GetValue(SpacingProperty);
        set => SetValue(SpacingProperty, value);
    }

    public double ViewportWidth
    {
        get => (double)GetValue(ViewportWidthProperty);
        set => SetValue(ViewportWidthProperty, value);
    }

    protected override Size MeasureOverride(Size availableSize)
    {
        int count = InternalChildren.Count;
        _widths = Array.Empty<double>();
        if (count == 0) return new Size(0, 0);

        double spacing = Math.Max(0, Spacing);
        double viewport = ResolveViewport(availableSize.Width);
        double gapTotal = spacing * (count - 1);

        // Natural width of every pill. Text trimming only kicks in when a pill
        // is later measured with the width we assign it.
        var natural = new double[count];
        double height = 0;
        for (int i = 0; i < count; i++)
        {
            var child = InternalChildren[i];
            child.Measure(new Size(double.PositiveInfinity, availableSize.Height));
            natural[i] = Math.Max(0, child.DesiredSize.Width);
            height = Math.Max(height, child.DesiredSize.Height);
        }

        // Same cap as the Android bar: about three max-length subscriptions fit.
        double maxPillWidth = viewport > 0
            ? Math.Max(1, (viewport - spacing * 2) / 3)
            : double.PositiveInfinity;
        var capped = new double[count];
        double naturalTotal = gapTotal;
        for (int i = 0; i < count; i++)
        {
            capped[i] = Math.Min(natural[i], maxPillWidth);
            naturalTotal += capped[i];
        }

        var widths = new double[count];
        double desiredWidth;
        if (viewport > 0 && naturalTotal <= viewport)
        {
            // Everything fits: stretch the pills proportionally to their content
            // so the subscriptions themselves decide the full bar width.
            double extra = viewport - naturalTotal;
            double baseWidth = Math.Max(1, naturalTotal - gapTotal);
            double assigned = 0;
            for (int i = 0; i < count; i++)
            {
                widths[i] = i == count - 1
                    ? Math.Max(0, viewport - gapTotal - assigned)
                    : capped[i] + extra * capped[i] / baseWidth;
                assigned += widths[i];
            }
            desiredWidth = viewport;
        }
        else
        {
            // More pills than fit: keep the capped widths and let the
            // ScrollViewer scroll horizontally.
            Array.Copy(capped, widths, count);
            desiredWidth = naturalTotal;
        }

        for (int i = 0; i < count; i++)
        {
            var child = InternalChildren[i];
            child.Measure(new Size(widths[i], availableSize.Height));
            height = Math.Max(height, child.DesiredSize.Height);
        }

        _widths = widths;
        return new Size(desiredWidth, height);
    }

    protected override Size ArrangeOverride(Size finalSize)
    {
        double spacing = Math.Max(0, Spacing);
        double x = 0;
        double height = 0;
        for (int i = 0; i < InternalChildren.Count; i++)
        {
            var child = InternalChildren[i];
            double width = i < _widths.Length ? _widths[i] : child.DesiredSize.Width;
            double childHeight = Math.Max(child.DesiredSize.Height, finalSize.Height);
            child.Arrange(new Rect(x, 0, width, childHeight));
            x += width + spacing;
            height = Math.Max(height, childHeight);
        }
        return new Size(Math.Max(0, x - spacing), height);
    }

    private double ResolveViewport(double availableWidth)
    {
        if (!double.IsNaN(ViewportWidth) && ViewportWidth > 0) return ViewportWidth;
        if (!double.IsInfinity(availableWidth) && availableWidth > 0) return availableWidth;
        return 0;
    }
}
