using System;
using System.Collections.Generic;
using System.ComponentModel;

namespace MaterialVpn;

/// <summary>A server location offered inside a plan tier: a simplified vector
/// flag (see <see cref="CountryFlag"/>) plus the place it points at.</summary>
public sealed class TierCountry
{
    public string Code { get; }
    public string Country { get; }
    public string City { get; }
    public string Description { get; }

    public TierCountry(string code, string country, string city, string description)
    {
        Code = code;
        Country = country;
        City = city;
        Description = description;
    }
}

/// <summary>One of the three subscription tiers shown on the Plans page.
/// Notifies the page when the billing cycle or selection changes so the price
/// row and the CTA bar stay in sync.</summary>
public sealed class PlanTier : INotifyPropertyChanged
{
    private bool _isSelected;

    public MainViewModel Owner { get; }
    public string Id { get; }
    public string Name { get; }
    public string Tagline { get; }
    public IReadOnlyList<string> Features { get; }
    public IReadOnlyList<TierCountry> Locations { get; }
    public string? MoreLocations { get; }
    public bool IsFeatured { get; }
    public double MonthlyPrice { get; }
    public double YearlyPrice { get; }

    public PlanTier(MainViewModel owner, string id, string name, string tagline,
        double monthlyPrice, double yearlyPrice, bool isFeatured,
        IEnumerable<string> features, IEnumerable<TierCountry> locations, string? moreLocations = null)
    {
        Owner = owner;
        Id = id;
        Name = name;
        Tagline = tagline;
        MonthlyPrice = monthlyPrice;
        YearlyPrice = yearlyPrice;
        IsFeatured = isFeatured;
        Features = new List<string>(features);
        Locations = new List<TierCountry>(locations);
        MoreLocations = moreLocations;
    }

    public bool IsSelected
    {
        get => _isSelected;
        set
        {
            if (_isSelected == value) return;
            _isSelected = value;
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsSelected)));
        }
    }

    public string PriceDisplay =>
        (Owner.IsYearly ? YearlyPrice : MonthlyPrice).ToString("$0.00");

    public string PriceUnit => Owner.IsYearly ? "/yr" : "/mo";

    public string PriceHint => Owner.IsYearly
        ? "billed yearly · 2 months free"
        : "billed monthly · cancel anytime";

    public void NotifyPricingChanged()
    {
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(PriceDisplay)));
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(PriceUnit)));
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(PriceHint)));
    }

    public event PropertyChangedEventHandler? PropertyChanged;

    /// <summary>The three tiers as the product defines them, low to high:
    /// Native, Adaptive, Expressive.</summary>
    public static List<PlanTier> CreateCatalog(MainViewModel owner) => new()
    {
        new PlanTier(owner, "native", "Native",
            "Solid, no-nonsense privacy for everyday browsing.",
            3.99, 35.88, isFeatured: false,
            features: new[]
            {
                "4 server locations",
                "Unlimited bandwidth",
                "VLESS tunnel with Reality encryption",
                "1 device at a time",
                "Kill switch",
            },
            locations: new[]
            {
                new TierCountry("US", "United States", "New York", "East-coast edge, great for general browsing"),
                new TierCountry("DE", "Germany", "Frankfurt", "Central European hub with peered transit"),
                new TierCountry("NL", "Netherlands", "Amsterdam", "Friendly to torrenting, privacy-first laws"),
                new TierCountry("PL", "Poland", "Warsaw", "Low latency across Eastern Europe"),
            }),

        new PlanTier(owner, "adaptive", "Adaptive",
            "Smart routing that adapts to streaming, gaming and calls.",
            7.99, 71.88, isFeatured: false,
            features: new[]
            {
                "Everything in Native",
                "12 server locations",
                "Streaming & gaming optimized routes",
                "3 devices at once",
                "Split tunneling",
            },
            locations: new[]
            {
                new TierCountry("US", "United States", "New York", "East-coast edge, great for general browsing"),
                new TierCountry("DE", "Germany", "Frankfurt", "Central European hub with peered transit"),
                new TierCountry("NL", "Netherlands", "Amsterdam", "Friendly to torrenting, privacy-first laws"),
                new TierCountry("PL", "Poland", "Warsaw", "Low latency across Eastern Europe"),
                new TierCountry("FR", "France", "Paris", "Optimized paths to streaming catalogs"),
                new TierCountry("GB", "United Kingdom", "London", "Low latency to UK streaming and sport"),
                new TierCountry("SE", "Sweden", "Stockholm", "Nordic edge with gaming-friendly routing"),
                new TierCountry("JP", "Japan", "Tokyo", "Low-ping routes for game servers"),
                new TierCountry("SG", "Singapore", "Singapore", "Asia-Pacific hub, bypasses regional blocks"),
                new TierCountry("CA", "Canada", "Toronto", "North-American catalog access"),
                new TierCountry("KR", "South Korea", "Seoul", "Esports-grade latency"),
                new TierCountry("CH", "Switzerland", "Zurich", "Strong privacy jurisdiction"),
            }),

        new PlanTier(owner, "expressive", "Expressive",
            "The whole network, everywhere you go. Our best value.",
            12.99, 119.88, isFeatured: true,
            features: new[]
            {
                "Everything in Adaptive",
                "34 server locations",
                "10 devices at once",
                "Priority 10 Gbps routing",
                "Dedicated IP option",
                "24/7 human support",
            },
            locations: new[]
            {
                new TierCountry("US", "United States", "New York", "East-coast edge, great for general browsing"),
                new TierCountry("DE", "Germany", "Frankfurt", "Central European hub with peered transit"),
                new TierCountry("NL", "Netherlands", "Amsterdam", "Friendly to torrenting, privacy-first laws"),
                new TierCountry("PL", "Poland", "Warsaw", "Low latency across Eastern Europe"),
                new TierCountry("FR", "France", "Paris", "Optimized paths to streaming catalogs"),
                new TierCountry("GB", "United Kingdom", "London", "Low latency to UK streaming and sport"),
                new TierCountry("SE", "Sweden", "Stockholm", "Nordic edge with gaming-friendly routing"),
                new TierCountry("JP", "Japan", "Tokyo", "Low-ping routes for game servers"),
                new TierCountry("SG", "Singapore", "Singapore", "Asia-Pacific hub, bypasses regional blocks"),
                new TierCountry("CA", "Canada", "Toronto", "North-American catalog access"),
                new TierCountry("KR", "South Korea", "Seoul", "Esports-grade latency"),
                new TierCountry("CH", "Switzerland", "Zurich", "Strong privacy jurisdiction"),
                new TierCountry("ES", "Spain", "Madrid", "Iberian edge, sports streaming ready"),
                new TierCountry("IT", "Italy", "Milan", "Southern European transit hub"),
                new TierCountry("AU", "Australia", "Sydney", "Oceanic coverage with low jitter"),
                new TierCountry("BR", "Brazil", "São Paulo", "Latin-American catalog access"),
                new TierCountry("TR", "Türkiye", "Istanbul", "Bridge between Europe and Asia"),
                new TierCountry("UA", "Ukraine", "Kyiv", "Unblocks local services abroad"),
                new TierCountry("IN", "India", "Mumbai", "South-Asian edge with high throughput"),
            },
            moreLocations: "+ 15 more locations"),
    };
}
