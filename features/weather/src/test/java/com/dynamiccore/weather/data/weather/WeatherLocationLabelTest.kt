package com.dynamiccore.weather.data.weather

import org.junit.Assert.assertEquals
import org.junit.Test

class WeatherLocationLabelTest {

    @Test
    fun prefersDistinctSubLocalityWhenNeighborhoodModeEnabled() {
        val addresses = listOf(
            AddressFields(
                locality = "Roma",
                subLocality = "Tufello",
                subAdminArea = "Città Metropolitana di Roma Capitale",
                adminArea = "Lazio"
            )
        )
        assertEquals(
            "Tufello · Roma",
            WeatherLocationProvider.pickBestLocationLabel(addresses, preferNeighborhood = true)
        )
        assertEquals(
            "Roma",
            WeatherLocationProvider.pickBestLocationLabel(addresses, preferNeighborhood = false)
        )
    }

    @Test
    fun keepsDistinctLocalitySuchAsFonteNuova() {
        val addresses = listOf(
            AddressFields(
                locality = "Fonte Nuova",
                subLocality = null,
                subAdminArea = "Città Metropolitana di Roma Capitale",
                adminArea = "Lazio"
            )
        )
        assertEquals(
            "Fonte Nuova",
            WeatherLocationProvider.pickBestLocationLabel(addresses, preferNeighborhood = true)
        )
        assertEquals(
            "Fonte Nuova",
            WeatherLocationProvider.pickBestLocationLabel(addresses, preferNeighborhood = false)
        )
    }

    @Test
    fun fallsBackCleanlyWhenFieldsAreMissing() {
        val addresses = listOf(
            AddressFields(
                locality = null,
                subLocality = null,
                subAdminArea = "Torino",
                adminArea = "Piemonte"
            )
        )
        assertEquals(
            "Torino",
            WeatherLocationProvider.pickBestLocationLabel(addresses, preferNeighborhood = true)
        )
        assertEquals(
            "Posizione attuale",
            WeatherLocationProvider.pickBestLocationLabel(emptyList(), preferNeighborhood = true)
        )
    }

    @Test
    fun usesCoordinatesWhenGeocoderReturnsNoUsefulName() {
        assertEquals(
            "Posizione (41.9028, 12.4964)",
            WeatherLocationProvider.pickBestLocationLabel(
                addresses = emptyList(),
                preferNeighborhood = true,
                fallbackLabel = "Posizione (41.9028, 12.4964)"
            )
        )
    }

    @Test
    fun doesNotUseMetropolitanAreaAsTheCityWhenLocalityIsUnavailable() {
        val addresses = listOf(
            AddressFields(
                locality = null,
                subLocality = "Roma",
                subAdminArea = "Città Metropolitana di Roma Capitale",
                adminArea = "Lazio"
            )
        )
        assertEquals(
            "Roma",
            WeatherLocationProvider.pickBestLocationLabel(addresses, preferNeighborhood = true)
        )
    }

    @Test
    fun neighborhoodModeFallsBackToTheComuneWhenNoDistinctNeighborhoodExists() {
        val addresses = listOf(
            AddressFields(locality = "Roma", subLocality = "Roma")
        )
        assertEquals(
            "Roma",
            WeatherLocationProvider.pickBestLocationLabel(addresses, preferNeighborhood = true)
        )
    }

    @Test
    fun keepsSpecificUrbanZoneWhenItsNameIncludesTheCity() {
        val addresses = listOf(
            AddressFields(locality = "Roma", subLocality = "Roma Centro")
        )
        assertEquals(
            "Roma Centro · Roma",
            WeatherLocationProvider.pickBestLocationLabel(addresses, preferNeighborhood = true)
        )
    }

    @Test
    fun extractsNeighborhoodOverMunicipioFromNominatimForTufelloAndMontesacro() {
        val tufelloJson = """
            {
              "address": {
                "neighbourhood": "Tufello",
                "suburb": "Municipio Roma III",
                "city": "Roma",
                "county": "Città metropolitana di Roma Capitale",
                "state": "Lazio"
              }
            }
        """.trimIndent()
        val tufelloFields = WeatherLocationProvider.parseNominatimAddressJson(tufelloJson)
        assertEquals(
            "Tufello · Roma",
            WeatherLocationProvider.pickBestLocationLabel(tufelloFields, preferNeighborhood = true)
        )
        assertEquals(
            "Roma",
            WeatherLocationProvider.pickBestLocationLabel(tufelloFields, preferNeighborhood = false)
        )

        val montesacroJson = """
            {
              "address": {
                "quarter": "Monte Sacro",
                "suburb": "Municipio Roma III",
                "city": "Roma",
                "state": "Lazio"
              }
            }
        """.trimIndent()
        val montesacroFields = WeatherLocationProvider.parseNominatimAddressJson(montesacroJson)
        assertEquals(
            "Monte Sacro · Roma",
            WeatherLocationProvider.pickBestLocationLabel(montesacroFields, preferNeighborhood = true)
        )
    }

    @Test
    fun extractsMunicipalityAndFrazioneFromNominatimForFonteNuova() {
        val fonteNuovaJson = """
            {
              "address": {
                "hamlet": "Tor Lupara",
                "town": "Fonte Nuova",
                "county": "Città metropolitana di Roma Capitale",
                "state": "Lazio"
              }
            }
        """.trimIndent()
        val fields = WeatherLocationProvider.parseNominatimAddressJson(fonteNuovaJson)
        assertEquals(
            "Tor Lupara · Fonte Nuova",
            WeatherLocationProvider.pickBestLocationLabel(fields, preferNeighborhood = true)
        )
        assertEquals(
            "Fonte Nuova",
            WeatherLocationProvider.pickBestLocationLabel(fields, preferNeighborhood = false)
        )
    }

    @Test
    fun prefersRealNeighborhoodOverAdministrativeDistrictFromGeocoder() {
        val addresses = listOf(
            AddressFields(locality = "Roma", subLocality = "Municipio Roma III"),
            AddressFields(locality = "Roma", subLocality = "Tufello")
        )
        assertEquals(
            "Tufello · Roma",
            WeatherLocationProvider.pickBestLocationLabel(addresses, preferNeighborhood = true)
        )
    }
}
