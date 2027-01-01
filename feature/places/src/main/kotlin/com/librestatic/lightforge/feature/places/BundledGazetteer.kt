package com.librestatic.lightforge.feature.places

/**
 * Bundled gazetteer dataset of major world cities.
 * Sourced from GeoNames (geonames.org), CC BY 4.0 — selected major cities.
 * Major world cities plus a denser set for Argentina (Greater Buenos Aires and provincial capitals).
 * Storage: ~15KB compiled — well within the accepted storage budget.
 *
 * License: GeoNames data is available under Creative Commons Attribution 4.0.
 * This is a curated subset of major cities only.
 */
object BundledGazetteer {

    fun load(): List<OfflineGazetteer.CityEntry> = listOf(
        // Argentina
        OfflineGazetteer.CityEntry("Buenos Aires", "Argentina", "AR", "Buenos Aires F.D.", -34.6037, -58.3816, 15257000),
        OfflineGazetteer.CityEntry("Cordoba", "Argentina", "AR", "Cordoba", -31.4201, -64.1888, 1454000),
        OfflineGazetteer.CityEntry("Rosario", "Argentina", "AR", "Santa Fe", -32.9468, -60.6393, 1256000),
        OfflineGazetteer.CityEntry("Mendoza", "Argentina", "AR", "Mendoza", -32.8908, -68.8272, 115000),
        OfflineGazetteer.CityEntry("La Plata", "Argentina", "AR", "Buenos Aires", -34.9215, -57.9545, 740000),
        OfflineGazetteer.CityEntry("Mar del Plata", "Argentina", "AR", "Buenos Aires", -38.0023, -57.5575, 614000),
        OfflineGazetteer.CityEntry("Tucuman", "Argentina", "AR", "Tucuman", -26.8083, -65.2176, 794000),
        OfflineGazetteer.CityEntry("Salta", "Argentina", "AR", "Salta", -24.7821, -65.4232, 535000),
        OfflineGazetteer.CityEntry("Santa Fe", "Argentina", "AR", "Santa Fe", -31.6107, -60.6941, 415000),
        OfflineGazetteer.CityEntry("Bariloche", "Argentina", "AR", "Rio Negro", -41.1335, -71.3105, 110000),
        OfflineGazetteer.CityEntry("Ushuaia", "Argentina", "AR", "Tierra del Fuego", -54.8019, -68.3030, 75000),
        OfflineGazetteer.CityEntry("El Calafate", "Argentina", "AR", "Santa Cruz", -50.3375, -72.2642, 20000),
        OfflineGazetteer.CityEntry("Puerto Iguazu", "Argentina", "AR", "Misiones", -25.5961, -54.5763, 82000),
        OfflineGazetteer.CityEntry("Pilar", "Argentina", "AR", "Buenos Aires", -34.4587, -58.9142, 300000),
        OfflineGazetteer.CityEntry("Escobar", "Argentina", "AR", "Buenos Aires", -34.3486, -58.7903, 180000),
        OfflineGazetteer.CityEntry("Tortuguitas", "Argentina", "AR", "Buenos Aires", -34.4667, -58.7500, 140000),
        OfflineGazetteer.CityEntry("Malvinas Argentinas", "Argentina", "AR", "Buenos Aires", -34.5000, -58.6833, 320000),
        OfflineGazetteer.CityEntry("Jose C. Paz", "Argentina", "AR", "Buenos Aires", -34.5167, -58.7667, 280000),
        OfflineGazetteer.CityEntry("San Miguel", "Argentina", "AR", "Buenos Aires", -34.5439, -58.7125, 280000),
        OfflineGazetteer.CityEntry("Tigre", "Argentina", "AR", "Buenos Aires", -34.4260, -58.5797, 380000),
        OfflineGazetteer.CityEntry("San Isidro", "Argentina", "AR", "Buenos Aires", -34.4708, -58.5286, 290000),
        OfflineGazetteer.CityEntry("Vicente Lopez", "Argentina", "AR", "Buenos Aires", -34.5262, -58.4739, 270000),
        OfflineGazetteer.CityEntry("San Martin", "Argentina", "AR", "Buenos Aires", -34.5786, -58.5373, 410000),
        OfflineGazetteer.CityEntry("Moron", "Argentina", "AR", "Buenos Aires", -34.6534, -58.6198, 320000),
        OfflineGazetteer.CityEntry("Moreno", "Argentina", "AR", "Buenos Aires", -34.6500, -58.7917, 450000),
        OfflineGazetteer.CityEntry("Merlo", "Argentina", "AR", "Buenos Aires", -34.6667, -58.7278, 530000),
        OfflineGazetteer.CityEntry("Lujan", "Argentina", "AR", "Buenos Aires", -34.5703, -59.1050, 100000),
        OfflineGazetteer.CityEntry("Campana", "Argentina", "AR", "Buenos Aires", -34.1654, -58.9592, 94000),
        OfflineGazetteer.CityEntry("Zarate", "Argentina", "AR", "Buenos Aires", -34.0981, -59.0286, 114000),
        OfflineGazetteer.CityEntry("Avellaneda", "Argentina", "AR", "Buenos Aires", -34.6600, -58.3650, 340000),
        OfflineGazetteer.CityEntry("Quilmes", "Argentina", "AR", "Buenos Aires", -34.7206, -58.2546, 580000),
        OfflineGazetteer.CityEntry("Lanus", "Argentina", "AR", "Buenos Aires", -34.7000, -58.3917, 460000),
        OfflineGazetteer.CityEntry("Lomas de Zamora", "Argentina", "AR", "Buenos Aires", -34.7608, -58.4017, 616000),
        OfflineGazetteer.CityEntry("Mercedes", "Argentina", "AR", "Buenos Aires", -34.6515, -59.4307, 60000),
        OfflineGazetteer.CityEntry("Junin", "Argentina", "AR", "Buenos Aires", -34.5819, -60.9456, 90000),
        OfflineGazetteer.CityEntry("Pergamino", "Argentina", "AR", "Buenos Aires", -33.8895, -60.5736, 105000),
        OfflineGazetteer.CityEntry("San Nicolas de los Arroyos", "Argentina", "AR", "Buenos Aires", -33.3347, -60.2250, 130000),
        OfflineGazetteer.CityEntry("Tandil", "Argentina", "AR", "Buenos Aires", -37.3217, -59.1332, 123000),
        OfflineGazetteer.CityEntry("Olavarria", "Argentina", "AR", "Buenos Aires", -36.8927, -60.3225, 112000),
        OfflineGazetteer.CityEntry("Bahia Blanca", "Argentina", "AR", "Buenos Aires", -38.7183, -62.2661, 300000),
        OfflineGazetteer.CityEntry("Santa Rosa", "Argentina", "AR", "La Pampa", -36.6203, -64.2906, 120000),
        OfflineGazetteer.CityEntry("Rio Cuarto", "Argentina", "AR", "Cordoba", -33.1307, -64.3499, 160000),
        OfflineGazetteer.CityEntry("Parana", "Argentina", "AR", "Entre Rios", -31.7333, -60.5297, 250000),
        OfflineGazetteer.CityEntry("Gualeguaychu", "Argentina", "AR", "Entre Rios", -33.0097, -58.5172, 110000),
        OfflineGazetteer.CityEntry("Concordia", "Argentina", "AR", "Entre Rios", -31.3929, -58.0209, 150000),
        OfflineGazetteer.CityEntry("Rafaela", "Argentina", "AR", "Santa Fe", -31.2503, -61.4867, 100000),
        OfflineGazetteer.CityEntry("San Juan", "Argentina", "AR", "San Juan", -31.5375, -68.5364, 470000),
        OfflineGazetteer.CityEntry("San Luis", "Argentina", "AR", "San Luis", -33.2950, -66.3356, 180000),
        OfflineGazetteer.CityEntry("San Rafael", "Argentina", "AR", "Mendoza", -34.6177, -68.3301, 110000),
        OfflineGazetteer.CityEntry("Neuquen", "Argentina", "AR", "Neuquen", -38.9516, -68.0591, 230000),
        OfflineGazetteer.CityEntry("Trelew", "Argentina", "AR", "Chubut", -43.2489, -65.3051, 100000),
        OfflineGazetteer.CityEntry("Comodoro Rivadavia", "Argentina", "AR", "Chubut", -45.8641, -67.4966, 180000),
        OfflineGazetteer.CityEntry("Rio Gallegos", "Argentina", "AR", "Santa Cruz", -51.6226, -69.2181, 100000),
        OfflineGazetteer.CityEntry("Santiago del Estero", "Argentina", "AR", "Santiago del Estero", -27.7951, -64.2615, 250000),
        OfflineGazetteer.CityEntry("San Salvador de Jujuy", "Argentina", "AR", "Jujuy", -24.1858, -65.2995, 260000),
        OfflineGazetteer.CityEntry("Catamarca", "Argentina", "AR", "Catamarca", -28.4696, -65.7852, 160000),
        OfflineGazetteer.CityEntry("La Rioja", "Argentina", "AR", "La Rioja", -29.4131, -66.8558, 180000),
        OfflineGazetteer.CityEntry("Resistencia", "Argentina", "AR", "Chaco", -27.4606, -58.9839, 290000),
        OfflineGazetteer.CityEntry("Corrientes", "Argentina", "AR", "Corrientes", -27.4692, -58.8306, 350000),
        OfflineGazetteer.CityEntry("Formosa", "Argentina", "AR", "Formosa", -26.1775, -58.1781, 220000),
        OfflineGazetteer.CityEntry("Posadas", "Argentina", "AR", "Misiones", -27.3671, -55.8961, 330000),

        // Brazil
        OfflineGazetteer.CityEntry("Sao Paulo", "Brazil", "BR", "Sao Paulo", -23.5505, -46.6333, 12320000),
        OfflineGazetteer.CityEntry("Rio de Janeiro", "Brazil", "BR", "Rio de Janeiro", -22.9068, -43.1729, 6748000),
        OfflineGazetteer.CityEntry("Brasilia", "Brazil", "BR", "Distrito Federal", -15.7939, -47.8828, 3055000),
        OfflineGazetteer.CityEntry("Salvador", "Brazil", "BR", "Bahia", -12.9714, -38.5014, 2887000),
        OfflineGazetteer.CityEntry("Fortaleza", "Brazil", "BR", "Ceara", -3.7172, -38.5433, 2687000),

        // Chile
        OfflineGazetteer.CityEntry("Santiago", "Chile", "CL", "Region Metropolitana", -33.4489, -70.6693, 6767000),
        OfflineGazetteer.CityEntry("Valparaiso", "Chile", "CL", "Valparaiso", -33.0472, -71.6127, 315000),

        // Uruguay
        OfflineGazetteer.CityEntry("Montevideo", "Uruguay", "UY", "Montevideo", -34.9011, -56.1645, 1757000),

        // USA
        OfflineGazetteer.CityEntry("New York", "United States", "US", "New York", 40.7128, -74.0060, 8336000),
        OfflineGazetteer.CityEntry("Los Angeles", "United States", "US", "California", 34.0522, -118.2437, 3979000),
        OfflineGazetteer.CityEntry("Chicago", "United States", "US", "Illinois", 41.8781, -87.6298, 2693000),
        OfflineGazetteer.CityEntry("Houston", "United States", "US", "Texas", 29.7604, -95.3698, 2320000),
        OfflineGazetteer.CityEntry("Miami", "United States", "US", "Florida", 25.7617, -80.1918, 467000),
        OfflineGazetteer.CityEntry("San Francisco", "United States", "US", "California", 37.7749, -122.4194, 874000),
        OfflineGazetteer.CityEntry("Washington D.C.", "United States", "US", "District of Columbia", 38.9072, -77.0369, 705000),

        // Mexico
        OfflineGazetteer.CityEntry("Mexico City", "Mexico", "MX", "Ciudad de Mexico", 19.4326, -99.1332, 9209000),

        // Europe
        OfflineGazetteer.CityEntry("London", "United Kingdom", "GB", "England", 51.5074, -0.1278, 9000000),
        OfflineGazetteer.CityEntry("Paris", "France", "FR", "Ile-de-France", 48.8566, 2.3522, 2161000),
        OfflineGazetteer.CityEntry("Madrid", "Spain", "ES", "Madrid", 40.4168, -3.7038, 3223000),
        OfflineGazetteer.CityEntry("Barcelona", "Spain", "ES", "Catalonia", 41.3851, 2.1734, 1620000),
        OfflineGazetteer.CityEntry("Rome", "Italy", "IT", "Lazio", 41.9028, 12.4964, 2873000),
        OfflineGazetteer.CityEntry("Milan", "Italy", "IT", "Lombardy", 45.4642, 9.1900, 1404000),
        OfflineGazetteer.CityEntry("Berlin", "Germany", "DE", "Berlin", 52.5200, 13.4050, 3769000),
        OfflineGazetteer.CityEntry("Munich", "Germany", "DE", "Bavaria", 48.1351, 11.5820, 1470000),
        OfflineGazetteer.CityEntry("Amsterdam", "Netherlands", "NL", "North Holland", 52.3676, 4.9041, 872000),
        OfflineGazetteer.CityEntry("Vienna", "Austria", "AT", "Vienna", 48.2082, 16.3738, 1897000),
        OfflineGazetteer.CityEntry("Lisbon", "Portugal", "PT", "Lisbon", 38.7223, -9.1393, 547000),
        OfflineGazetteer.CityEntry("Athens", "Greece", "GR", "Attica", 37.9838, 23.7275, 664000),
        OfflineGazetteer.CityEntry("Stockholm", "Sweden", "SE", "Stockholm", 59.3293, 18.0686, 975000),
        OfflineGazetteer.CityEntry("Copenhagen", "Denmark", "DK", "Capital Region", 55.6761, 12.5683, 601000),
        OfflineGazetteer.CityEntry("Oslo", "Norway", "NO", "Oslo", 59.9139, 10.7522, 634000),
        OfflineGazetteer.CityEntry("Helsinki", "Finland", "FI", "Uusimaa", 60.1699, 24.9384, 631000),
        OfflineGazetteer.CityEntry("Dublin", "Ireland", "IE", "Leinster", 53.3498, -6.2603, 544000),
        OfflineGazetteer.CityEntry("Brussels", "Belgium", "BE", "Brussels-Capital", 50.8503, 4.3517, 1019000),
        OfflineGazetteer.CityEntry("Zurich", "Switzerland", "CH", "Zurich", 47.3769, 8.5417, 415000),
        OfflineGazetteer.CityEntry("Prague", "Czech Republic", "CZ", "Prague", 50.0755, 14.4378, 1309000),
        OfflineGazetteer.CityEntry("Warsaw", "Poland", "PL", "Masovian", 52.2297, 21.0122, 1790000),

        // Asia
        OfflineGazetteer.CityEntry("Tokyo", "Japan", "JP", "Tokyo", 35.6762, 139.6503, 13960000),
        OfflineGazetteer.CityEntry("Osaka", "Japan", "JP", "Osaka", 34.6937, 135.5023, 2691000),
        OfflineGazetteer.CityEntry("Seoul", "South Korea", "KR", "Seoul", 37.5665, 126.9780, 9776000),
        OfflineGazetteer.CityEntry("Beijing", "China", "CN", "Beijing", 39.9042, 116.4074, 21710000),
        OfflineGazetteer.CityEntry("Shanghai", "China", "CN", "Shanghai", 31.2304, 121.4737, 24150000),
        OfflineGazetteer.CityEntry("Hong Kong", "China", "CN", "Hong Kong", 22.3193, 114.1694, 7500000),
        OfflineGazetteer.CityEntry("Singapore", "Singapore", "SG", "Singapore", 1.3521, 103.8198, 5639000),
        OfflineGazetteer.CityEntry("Bangkok", "Thailand", "TH", "Bangkok", 13.7563, 100.5018, 10539000),
        OfflineGazetteer.CityEntry("Mumbai", "India", "IN", "Maharashtra", 19.0760, 72.8777, 20410000),
        OfflineGazetteer.CityEntry("Delhi", "India", "IN", "Delhi", 28.7041, 77.1025, 32940000),
        OfflineGazetteer.CityEntry("Istanbul", "Turkey", "TR", "Istanbul", 41.0082, 28.9784, 15460000),
        OfflineGazetteer.CityEntry("Dubai", "United Arab Emirates", "AE", "Dubai", 25.2048, 55.2708, 3430000),
        OfflineGazetteer.CityEntry("Tel Aviv", "Israel", "IL", "Tel Aviv", 32.0853, 34.7818, 435000),

        // Africa
        OfflineGazetteer.CityEntry("Cairo", "Egypt", "EG", "Cairo", 30.0444, 31.2357, 9540000),
        OfflineGazetteer.CityEntry("Lagos", "Nigeria", "NG", "Lagos", 6.5244, 3.3792, 14862000),
        OfflineGazetteer.CityEntry("Nairobi", "Kenya", "KE", "Nairobi", -1.2921, 36.8219, 4397000),
        OfflineGazetteer.CityEntry("Cape Town", "South Africa", "ZA", "Western Cape", -33.9249, 18.4241, 4337000),
        OfflineGazetteer.CityEntry("Johannesburg", "South Africa", "ZA", "Gauteng", -26.2041, 28.0473, 5763000),
        OfflineGazetteer.CityEntry("Casablanca", "Morocco", "MA", "Casablanca", 33.5731, -7.5898, 3360000),
        OfflineGazetteer.CityEntry("Marrakech", "Morocco", "MA", "Marrakech", 31.6295, -7.9811, 928000),

        // Oceania
        OfflineGazetteer.CityEntry("Sydney", "Australia", "AU", "New South Wales", -33.8688, 151.2093, 5312000),
        OfflineGazetteer.CityEntry("Melbourne", "Australia", "AU", "Victoria", -37.8136, 144.9631, 5078000),
        OfflineGazetteer.CityEntry("Auckland", "New Zealand", "NZ", "Auckland", -36.8485, 174.7633, 1657000),
    )
}
