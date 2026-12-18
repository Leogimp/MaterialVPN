package com.materialvpn.feature.plans

/**
 * One server location inside a plan tier: a simplified vector flag (see
 * [CountryFlag]) plus the place it points at and what it is good for.
 */
data class TierLocation(
    val code: String,
    val country: String,
    val city: String,
    val description: String,
)

/**
 * One of the three subscription tiers shown on the Plans page, mirroring the
 * Windows client catalog low to high: Native, Adaptive, Expressive.
 */
data class PlanTier(
    val id: String,
    val name: String,
    val tagline: String,
    val monthlyPrice: Double,
    val yearlyPrice: Double,
    val isFeatured: Boolean,
    val features: List<String>,
    val locations: List<TierLocation>,
    val moreLocations: String? = null,
) {
    val monthlyPriceText: String get() = formatUsd(monthlyPrice)
    val yearlyPriceText: String get() = formatUsd(yearlyPrice)
}

/** Formats a price as "$12.99" without locale surprises. */
internal fun formatUsd(price: Double): String = "$" + String.format("%,.2f", price)

/** The three tiers, low to high: Native, Adaptive, Expressive. */
object PlanCatalog {
    private val coreLocations =
        listOf(
            TierLocation("US", "United States", "New York", "East-coast edge, great for general browsing"),
            TierLocation("DE", "Germany", "Frankfurt", "Central European hub with peered transit"),
            TierLocation("NL", "Netherlands", "Amsterdam", "Friendly to torrenting, privacy-first laws"),
            TierLocation("PL", "Poland", "Warsaw", "Low latency across Eastern Europe"),
        )

    private val adaptiveLocations =
        coreLocations +
            listOf(
                TierLocation("FR", "France", "Paris", "Optimized paths to streaming catalogs"),
                TierLocation("GB", "United Kingdom", "London", "Low latency to UK streaming and sport"),
                TierLocation("SE", "Sweden", "Stockholm", "Nordic edge with gaming-friendly routing"),
                TierLocation("JP", "Japan", "Tokyo", "Low-ping routes for game servers"),
                TierLocation("SG", "Singapore", "Singapore", "Asia-Pacific hub, bypasses regional blocks"),
                TierLocation("CA", "Canada", "Toronto", "North-American catalog access"),
                TierLocation("KR", "South Korea", "Seoul", "Esports-grade latency"),
                TierLocation("CH", "Switzerland", "Zurich", "Strong privacy jurisdiction"),
            )

    fun tiers(): List<PlanTier> =
        listOf(
            PlanTier(
                id = "native",
                name = "Native",
                tagline = "Solid, no-nonsense privacy for everyday browsing.",
                monthlyPrice = 3.99,
                yearlyPrice = 35.88,
                isFeatured = false,
                features =
                    listOf(
                        "4 server locations",
                        "Unlimited bandwidth",
                        "VLESS tunnel with Reality encryption",
                        "1 device at a time",
                        "Kill switch",
                    ),
                locations = coreLocations,
            ),
            PlanTier(
                id = "adaptive",
                name = "Adaptive",
                tagline = "Smart routing that adapts to streaming, gaming and calls.",
                monthlyPrice = 7.99,
                yearlyPrice = 71.88,
                isFeatured = false,
                features =
                    listOf(
                        "Everything in Native",
                        "12 server locations",
                        "Streaming & gaming optimized routes",
                        "3 devices at once",
                        "Split tunneling",
                    ),
                locations = adaptiveLocations,
            ),
            PlanTier(
                id = "expressive",
                name = "Expressive",
                tagline = "The whole network, everywhere you go. Our best value.",
                monthlyPrice = 12.99,
                yearlyPrice = 119.88,
                isFeatured = true,
                features =
                    listOf(
                        "Everything in Adaptive",
                        "34 server locations",
                        "10 devices at once",
                        "Priority 10 Gbps routing",
                        "Dedicated IP option",
                        "24/7 human support",
                    ),
                locations =
                    adaptiveLocations +
                        listOf(
                            TierLocation("ES", "Spain", "Madrid", "Iberian edge, sports streaming ready"),
                            TierLocation("IT", "Italy", "Milan", "Southern European transit hub"),
                            TierLocation("AU", "Australia", "Sydney", "Oceanic coverage with low jitter"),
                            TierLocation("BR", "Brazil", "São Paulo", "Latin-American catalog access"),
                            TierLocation("TR", "Türkiye", "Istanbul", "Bridge between Europe and Asia"),
                            TierLocation("UA", "Ukraine", "Kyiv", "Unblocks local services abroad"),
                            TierLocation("IN", "India", "Mumbai", "South-Asian edge with high throughput"),
                        ),
                moreLocations = "+ 15 more locations",
            ),
        )
}
