package com.jhellerstedt.dawarich

import com.jhellerstedt.dawarich.api.models.DawarichPlace
import com.jhellerstedt.dawarich.api.models.DawarichTag
import com.jhellerstedt.dawarich.data.DawarichConnection
import com.jhellerstedt.dawarich.location.Fix
import com.jhellerstedt.dawarich.location.FixSource
import com.jhellerstedt.dawarich.location.LocationHelper
import com.jhellerstedt.dawarich.ui.HomeGateway
import com.jhellerstedt.dawarich.ui.HomeViewModel
import com.jhellerstedt.dawarich.util.LocationDisplay
import com.jhellerstedt.dawarich.util.LocationPhase
import com.jhellerstedt.dawarich.util.ServerReachability
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HomeRefreshTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeHomeGateway(
        var connection: DawarichConnection? = DawarichConnection(
            baseUrl = "https://dawarich.example",
            apiKey = "secret",
            autoUploadEnabled = true,
        ),
        initialAutoUpload: Boolean = true,
        var cachedPlaces: List<DawarichPlace> = emptyList(),
        var preferredNearbyTags: List<String> = listOf("", ""),
        var onAwaitFix: suspend () -> Fix? = { null },
        var onReverseGeocode: suspend (DawarichConnection, Fix) -> String? = { _, _ -> null },
        var onUpload: suspend (DawarichConnection, Fix) -> Unit = { _, _ -> },
    ) : HomeGateway {
        private val autoUploadFlow = MutableStateFlow(initialAutoUpload)
        override val autoUploadEnabled: Flow<Boolean> = autoUploadFlow

        var awaitFixCalls = 0
        var resetHttpCalls = 0
        val uploadedFixes = mutableListOf<Fix>()
        val geocodedFixes = mutableListOf<Fix>()

        fun setAutoUpload(enabled: Boolean) {
            autoUploadFlow.value = enabled
            connection = connection?.copy(autoUploadEnabled = enabled)
        }

        override suspend fun getConnection(): DawarichConnection? = connection

        override suspend fun isAutoUploadEnabled(): Boolean = autoUploadFlow.value

        override suspend fun loadCachedPlaces(): List<DawarichPlace> = cachedPlaces

        override suspend fun loadPreferredNearbyTags(): List<String> = preferredNearbyTags

        override suspend fun awaitAcceptableCurrentFix(): Fix? {
            awaitFixCalls++
            return onAwaitFix()
        }

        override suspend fun reverseGeocode(connection: DawarichConnection, fix: Fix): String? {
            geocodedFixes += fix
            return onReverseGeocode(connection, fix)
        }

        override suspend fun uploadFix(connection: DawarichConnection, fix: Fix) {
            onUpload(connection, fix)
            uploadedFixes += fix
        }

        override fun resetHttpTransport() {
            resetHttpCalls++
        }
    }

    @Test
    fun refreshForcesFreshGpsAndUploadsNewPointWhenContinuousTrackingOn() = runTest(testDispatcher) {
        var now = 1_796_000_000_000L
        val openFix = Fix(-33.8688, 151.2093, accuracyMeters = 10.0, timestampMs = now + 500L, source = FixSource.Current)
        val refreshFix = Fix(-33.8750, 151.2150, accuracyMeters = 6.0, timestampMs = now + 5_000L, source = FixSource.Current)
        val places = listOf(
            DawarichPlace(id = 1, name = "Circular Quay", latitude = -33.8617, longitude = 151.2108),
            DawarichPlace(id = 2, name = "Hyde Park", latitude = -33.8731, longitude = 151.2113),
            DawarichPlace(id = 3, name = "Surry Hills", latitude = -33.8840, longitude = 151.2120),
        )
        val queuedFixes = ArrayDeque(listOf(openFix, refreshFix))
        val gateway = FakeHomeGateway(
            initialAutoUpload = true,
            cachedPlaces = places,
            onAwaitFix = {
                val next = queuedFixes.removeFirst()
                now = next.timestampMs!!
                next
            },
            onReverseGeocode = { _, fix ->
                if (fix == openFix) "George St" else "Elizabeth St"
            },
        )
        val vm = HomeViewModel(gateway = gateway, nowMs = { now }, sleep = { now += it })

        // Initial open resolves and uploads openFix.
        vm.onHomeShown()
        advanceUntilIdle()
        assertEquals(1, gateway.awaitFixCalls)
        assertEquals(listOf(openFix), gateway.uploadedFixes)
        assertEquals("George St (GPS ±10m) ✅", vm.locationLine())

        // Tapping Refresh forces a fresh GPS wait and uploads refreshFix.
        now += 3_000L
        vm.refreshLocation()
        assertEquals(LocationPhase.Updating, vm.uiState.value.locationPhase)
        assertEquals(LocationDisplay.UPDATING, vm.locationLine())
        assertFalse(vm.uiState.value.openUploadSucceeded)
        assertTrue(vm.uiState.value.nearestPlaces.isEmpty())

        advanceUntilIdle()
        assertEquals(2, gateway.awaitFixCalls)
        assertEquals(listOf(openFix, refreshFix), gateway.uploadedFixes)
        assertEquals(LocationPhase.Ready, vm.uiState.value.locationPhase)
        assertEquals(refreshFix, vm.uiState.value.fix)
        assertTrue(vm.uiState.value.openUploadSucceeded)
        assertEquals("Elizabeth St (GPS ±6m) ✅", vm.locationLine())
        assertEquals("Hyde Park", vm.uiState.value.nearestPlaces.first().place.name)
        assertEquals(2, vm.uiState.value.nearestPlaces.size)
        assertNull(vm.uiState.value.statusMessage)
    }

    @Test
    fun refreshUploadsNewPointEvenWhenContinuousTrackingOff() = runTest(testDispatcher) {
        var now = 1_796_000_000_000L
        val openFix = Fix(-33.8688, 151.2093, accuracyMeters = 12.0, timestampMs = now + 500L, source = FixSource.Current)
        val refreshFix = Fix(-33.8700, 151.2100, accuracyMeters = 8.0, timestampMs = now + 4_000L, source = FixSource.Current)
        val reopenFix = Fix(-33.8710, 151.2110, accuracyMeters = 9.0, timestampMs = now + 9_000L, source = FixSource.Current)
        val queuedFixes = ArrayDeque(listOf(openFix, refreshFix, reopenFix))
        val gateway = FakeHomeGateway(
            connection = DawarichConnection(
                baseUrl = "https://dawarich.example",
                apiKey = "secret",
                autoUploadEnabled = false,
            ),
            initialAutoUpload = false,
            cachedPlaces = listOf(
                DawarichPlace(id = 1, name = "Office", latitude = -33.8701, longitude = 151.2101),
            ),
            onAwaitFix = {
                val next = queuedFixes.removeFirst()
                now = next.timestampMs!!
                next
            },
            onReverseGeocode = { _, fix ->
                when (fix) {
                    openFix -> "First St"
                    refreshFix -> "Second St"
                    else -> "Third St"
                }
            },
        )
        val vm = HomeViewModel(gateway = gateway, nowMs = { now }, sleep = { now += it })

        // Normal open with continuous tracking OFF does NOT upload.
        vm.onHomeShown()
        advanceUntilIdle()
        assertEquals(LocationPhase.Ready, vm.uiState.value.locationPhase)
        assertTrue(gateway.uploadedFixes.isEmpty())
        assertEquals("First St (GPS ±12m)", vm.locationLine())

        // Explicit Refresh tap forces fresh GPS AND uploads even though continuous tracking is OFF.
        now += 2_000L
        vm.refreshLocation()
        advanceUntilIdle()
        assertEquals(listOf(refreshFix), gateway.uploadedFixes)
        assertTrue(vm.uiState.value.openUploadSucceeded)
        assertEquals("Second St (GPS ±8m) ✅", vm.locationLine())
        assertEquals("Office", vm.uiState.value.nearestPlaces.single().place.name)

        // Subsequent normal open still respects continuous tracking OFF (no upload).
        now += 3_000L
        vm.onHomeShown()
        advanceUntilIdle()
        assertEquals(listOf(refreshFix), gateway.uploadedFixes)
        assertFalse(vm.uiState.value.openUploadSucceeded)
        assertEquals("Third St (GPS ±9m)", vm.locationLine())
    }

    @Test
    fun refreshSkipsUploadCleanlyWhenUnconfigured() = runTest(testDispatcher) {
        var now = 1_796_000_000_000L
        val freshFix = Fix(-33.8688, 151.2093, accuracyMeters = 10.0, timestampMs = now + 500L, source = FixSource.Current)
        val gateway = FakeHomeGateway(
            connection = null,
            initialAutoUpload = false,
            onAwaitFix = {
                now = freshFix.timestampMs!!
                freshFix
            },
        )
        val vm = HomeViewModel(gateway = gateway, nowMs = { now }, sleep = { now += it })

        vm.refreshLocation()
        advanceUntilIdle()

        assertEquals(1, gateway.awaitFixCalls)
        assertEquals(LocationPhase.Ready, vm.uiState.value.locationPhase)
        assertEquals(freshFix, vm.uiState.value.fix)
        assertTrue(gateway.uploadedFixes.isEmpty())
        assertFalse(vm.uiState.value.openUploadSucceeded)
        assertNull(vm.uiState.value.statusMessage)
        assertNull(vm.uiState.value.errorMessage)
        assertTrue(vm.locationLine().contains("GPS ±10m"))
        assertFalse(vm.locationLine().contains(LocationDisplay.UPLOAD_OK_MARK))
    }

    @Test
    fun refreshTimeoutNeverUploadsAndClearsForceUploadForLaterLeasePolls() = runTest(testDispatcher) {
        var now = 1_796_000_000_000L
        val gateway = FakeHomeGateway(
            connection = DawarichConnection(
                baseUrl = "https://dawarich.example",
                apiKey = "secret",
                autoUploadEnabled = false,
            ),
            initialAutoUpload = false,
            onAwaitFix = {
                now += 20_000L
                null
            },
        )
        val vm = HomeViewModel(gateway = gateway, nowMs = { now }, sleep = { now += it })

        vm.refreshLocation()
        advanceUntilIdle()

        assertEquals(LocationPhase.Unavailable, vm.uiState.value.locationPhase)
        assertEquals(LocationDisplay.NO_GPS, vm.locationLine())
        assertTrue(gateway.uploadedFixes.isEmpty())
        assertFalse(vm.uiState.value.openUploadSucceeded)
        assertNull(vm.uiState.value.statusMessage)

        // A later passive lease poll promotes Unavailable -> Ready, but must NOT
        // unexpectedly upload while continuous tracking is OFF.
        val laterFix = Fix(-33.8688, 151.2093, accuracyMeters = 10.0, timestampMs = now + 1_000L, source = FixSource.Current)
        now += 1_000L
        vm.onFix(laterFix)
        advanceUntilIdle()

        assertEquals(LocationPhase.Ready, vm.uiState.value.locationPhase)
        assertEquals(laterFix, vm.uiState.value.fix)
        assertTrue(gateway.uploadedFixes.isEmpty())
        assertFalse(vm.uiState.value.openUploadSucceeded)
    }

    @Test
    fun refreshRejectsStaleOrDefaultFixAndNeverUploadsIt() = runTest(testDispatcher) {
        var now = 1_796_000_000_000L
        val staleFix = Fix(
            latitude = -33.8688,
            longitude = 151.2093,
            accuracyMeters = 8.0,
            timestampMs = now - LocationHelper.MAX_FIX_AGE.inWholeMilliseconds - 10_000L,
            source = FixSource.Current,
        )
        val defaultFix = Fix(
            latitude = -33.8688,
            longitude = 151.2093,
            accuracyMeters = 5.0,
            timestampMs = now,
            source = FixSource.Default,
        )
        val queue = ArrayDeque(listOf(staleFix, defaultFix))
        val gateway = FakeHomeGateway(
            initialAutoUpload = true,
            onAwaitFix = { queue.removeFirst() },
        )
        val vm = HomeViewModel(gateway = gateway, nowMs = { now }, sleep = { now += it })

        vm.refreshLocation()
        advanceUntilIdle()
        assertEquals(LocationPhase.Unavailable, vm.uiState.value.locationPhase)
        assertTrue(gateway.uploadedFixes.isEmpty())

        vm.refreshLocation()
        advanceUntilIdle()
        assertEquals(LocationPhase.Unavailable, vm.uiState.value.locationPhase)
        assertTrue(gateway.uploadedFixes.isEmpty())
    }

    @Test
    fun refreshUploadFailureShowsStatusWithoutCheckmark() = runTest(testDispatcher) {
        var now = 1_796_000_000_000L
        val freshFix = Fix(-33.8688, 151.2093, accuracyMeters = 9.0, timestampMs = now + 500L, source = FixSource.Current)
        val gateway = FakeHomeGateway(
            connection = DawarichConnection(
                baseUrl = "https://dawarich.example",
                apiKey = "secret",
                autoUploadEnabled = false,
            ),
            initialAutoUpload = false,
            onAwaitFix = {
                now = freshFix.timestampMs!!
                freshFix
            },
            onReverseGeocode = { _, _ -> "Pitt St" },
            onUpload = { _, _ -> throw RuntimeException("network down") },
        )
        val vm = HomeViewModel(gateway = gateway, nowMs = { now }, sleep = { now += it })

        vm.refreshLocation()
        advanceUntilIdle()

        assertEquals(LocationPhase.Ready, vm.uiState.value.locationPhase)
        assertFalse(vm.uiState.value.openUploadSucceeded)
        assertEquals("Pitt St (GPS ±9m)", vm.locationLine())
        assertEquals("Upload failed", vm.uiState.value.statusMessage)
    }

    @Test
    fun openUploadFailureRetriesOnLaterLeaseFixAndShowsTick() = runTest(testDispatcher) {
        var now = 1_796_000_000_000L
        val openFix = Fix(-37.8136, 144.9631, accuracyMeters = 8.0, timestampMs = now + 400L, source = FixSource.Current)
        val laterFix = Fix(-37.8140, 144.9635, accuracyMeters = 7.0, timestampMs = now + 35_000L, source = FixSource.Current)
        var uploadAttempts = 0
        val gateway = FakeHomeGateway(
            initialAutoUpload = true,
            onAwaitFix = {
                now = openFix.timestampMs!!
                openFix
            },
            onReverseGeocode = { _, fix ->
                if (fix == laterFix) "Flinders St" else null
            },
            onUpload = { _, _ ->
                uploadAttempts++
                if (uploadAttempts == 1) {
                    throw RuntimeException("network down")
                }
            },
        )
        val vm = HomeViewModel(gateway = gateway, nowMs = { now }, sleep = { now += it })

        vm.onHomeShown()
        advanceUntilIdle()

        assertEquals(LocationPhase.Ready, vm.uiState.value.locationPhase)
        assertTrue(gateway.uploadedFixes.isEmpty())
        assertFalse(vm.uiState.value.openUploadSucceeded)
        assertEquals("Upload on open failed", vm.uiState.value.statusMessage)
        assertNull(vm.uiState.value.addressLabel)
        assertEquals(1, uploadAttempts)

        now = laterFix.timestampMs!!
        vm.onFix(laterFix)
        advanceUntilIdle()

        assertEquals(laterFix, vm.uiState.value.fix)
        assertEquals("Flinders St", vm.uiState.value.addressLabel)
        assertEquals(listOf(laterFix), gateway.uploadedFixes)
        assertEquals(2, uploadAttempts)
        assertTrue(vm.uiState.value.openUploadSucceeded)
        assertEquals("Flinders St (GPS ±7m) ✅", vm.locationLine())
        assertNull(vm.uiState.value.statusMessage)
    }

    @Test
    fun openUploadFailureDoesNotLatchSoRefreshCanRetrySameSession() = runTest(testDispatcher) {
        var now = 1_796_000_000_000L
        val openFix = Fix(-37.8136, 144.9631, accuracyMeters = 9.0, timestampMs = now + 300L, source = FixSource.Current)
        val refreshFix = Fix(-37.8150, 144.9650, accuracyMeters = 6.0, timestampMs = now + 8_000L, source = FixSource.Current)
        var uploadAttempts = 0
        val queued = ArrayDeque(listOf(openFix, refreshFix))
        val gateway = FakeHomeGateway(
            initialAutoUpload = true,
            onAwaitFix = {
                val next = queued.removeFirst()
                now = next.timestampMs!!
                next
            },
            onReverseGeocode = { _, _ -> "Collins St" },
            onUpload = { _, _ ->
                uploadAttempts++
                if (uploadAttempts == 1) {
                    throw RuntimeException("network down")
                }
            },
        )
        val vm = HomeViewModel(gateway = gateway, nowMs = { now }, sleep = { now += it })

        vm.onHomeShown()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.openUploadSucceeded)
        assertEquals(1, uploadAttempts)

        vm.refreshLocation()
        advanceUntilIdle()

        assertEquals(listOf(refreshFix), gateway.uploadedFixes)
        assertEquals(2, uploadAttempts)
        assertTrue(vm.uiState.value.openUploadSucceeded)
        assertTrue(vm.locationLine().contains(LocationDisplay.UPLOAD_OK_MARK))
    }

    @Test
    fun openWithNullReverseGeocodeShowsCoordsExitsUpdatingAndUploads() = runTest(testDispatcher) {
        var now = 1_796_000_000_000L
        val freshFix = Fix(-33.9461, 151.1772, accuracyMeters = 8.0, timestampMs = now + 400L, source = FixSource.Current)
        val gateway = FakeHomeGateway(
            initialAutoUpload = true,
            onAwaitFix = {
                now = freshFix.timestampMs!!
                freshFix
            },
            onReverseGeocode = { _, _ -> null },
        )
        val vm = HomeViewModel(gateway = gateway, nowMs = { now }, sleep = { now += it })

        assertEquals(LocationPhase.Updating, vm.uiState.value.locationPhase)
        assertEquals(LocationDisplay.UPDATING, vm.locationLine())

        vm.onHomeShown()
        advanceUntilIdle()

        assertEquals(LocationPhase.Ready, vm.uiState.value.locationPhase)
        assertEquals(freshFix, vm.uiState.value.fix)
        assertNull(vm.uiState.value.addressLabel)
        assertEquals(listOf(freshFix), gateway.uploadedFixes)
        assertEquals(listOf(freshFix), gateway.geocodedFixes)
        assertTrue(vm.uiState.value.openUploadSucceeded)
        assertEquals("-33.94610, 151.17720 (GPS ±8m) ✅", vm.locationLine())
        assertFalse(vm.locationLine().contains(LocationDisplay.UPDATING))
        assertNull(vm.uiState.value.statusMessage)
    }

    @Test
    fun openWithBlankOrErrorReverseGeocodeStillReadyCoordsAndUpload() = runTest(testDispatcher) {
        var now = 1_796_000_000_000L
        val blankFix = Fix(-33.9461, 151.1772, accuracyMeters = 7.0, timestampMs = now + 300L, source = FixSource.Current)
        val errorFix = Fix(-33.9470, 151.1780, accuracyMeters = 5.0, timestampMs = now + 4_000L, source = FixSource.Current)
        val queued = ArrayDeque(listOf(blankFix, errorFix))
        val gateway = FakeHomeGateway(
            initialAutoUpload = true,
            onAwaitFix = {
                val next = queued.removeFirst()
                now = next.timestampMs!!
                next
            },
            onReverseGeocode = { _, fix ->
                if (fix == blankFix) {
                    "   "
                } else {
                    throw RuntimeException("nearby places unavailable")
                }
            },
        )
        val vm = HomeViewModel(gateway = gateway, nowMs = { now }, sleep = { now += it })

        vm.onHomeShown()
        advanceUntilIdle()
        assertEquals(LocationPhase.Ready, vm.uiState.value.locationPhase)
        assertEquals("   ", vm.uiState.value.addressLabel)
        assertEquals(listOf(blankFix), gateway.uploadedFixes)
        assertEquals("-33.94610, 151.17720 (GPS ±7m) ✅", vm.locationLine())

        now += 2_000L
        vm.refreshLocation()
        advanceUntilIdle()
        assertEquals(LocationPhase.Ready, vm.uiState.value.locationPhase)
        assertNull(vm.uiState.value.addressLabel)
        assertEquals(listOf(blankFix, errorFix), gateway.uploadedFixes)
        assertEquals("-33.94700, 151.17800 (GPS ±5m) ✅", vm.locationLine())
        assertFalse(vm.locationLine().contains(LocationDisplay.UPDATING))
        assertNull(vm.uiState.value.statusMessage)
    }

    @Test
    fun leasePromotionWithoutAddressShowsCoordsAndUploadsWhenTrackingOn() = runTest(testDispatcher) {
        var now = 1_796_000_000_000L
        val gateway = FakeHomeGateway(
            initialAutoUpload = true,
            onAwaitFix = {
                now += 20_000L
                null
            },
            onReverseGeocode = { _, _ -> null },
        )
        val vm = HomeViewModel(gateway = gateway, nowMs = { now }, sleep = { now += it })

        vm.onHomeShown()
        advanceUntilIdle()
        assertEquals(LocationPhase.Unavailable, vm.uiState.value.locationPhase)
        assertTrue(gateway.uploadedFixes.isEmpty())

        val laterFix = Fix(-33.9461, 151.1772, accuracyMeters = 11.0, timestampMs = now + 1_000L, source = FixSource.Current)
        now += 1_000L
        vm.onFix(laterFix)
        advanceUntilIdle()

        assertEquals(LocationPhase.Ready, vm.uiState.value.locationPhase)
        assertEquals(laterFix, vm.uiState.value.fix)
        assertNull(vm.uiState.value.addressLabel)
        assertEquals(listOf(laterFix), gateway.uploadedFixes)
        assertTrue(vm.uiState.value.openUploadSucceeded)
        assertEquals("-33.94610, 151.17720 (GPS ±11m) ✅", vm.locationLine())
    }

    @Test
    fun nearestPreviewUsesPreferredNearbyTagsWhenSet() = runTest(testDispatcher) {
        var now = 1_796_000_000_000L
        val fix = Fix(-33.8688, 151.2093, accuracyMeters = 8.0, timestampMs = now + 500L, source = FixSource.Current)
        val starred = DawarichTag(id = 1, name = "Starred")
        val potential = DawarichTag(id = 2, name = "Potential")
        val gateway = FakeHomeGateway(
            initialAutoUpload = false,
            preferredNearbyTags = listOf("Starred", "Potential"),
            cachedPlaces = listOf(
                DawarichPlace(
                    id = 1,
                    name = "Closest Cafe",
                    latitude = -33.8689,
                    longitude = 151.2093,
                    tags = listOf(DawarichTag(id = 3, name = "Cafe")),
                ),
                DawarichPlace(
                    id = 2,
                    name = "Far Starred",
                    latitude = -33.8800,
                    longitude = 151.2093,
                    tags = listOf(starred),
                ),
                DawarichPlace(
                    id = 3,
                    name = "Near Starred",
                    latitude = -33.8700,
                    longitude = 151.2093,
                    tags = listOf(starred),
                ),
                DawarichPlace(
                    id = 4,
                    name = "Near Potential",
                    latitude = -33.8720,
                    longitude = 151.2093,
                    tags = listOf(potential),
                ),
            ),
            onAwaitFix = {
                now = fix.timestampMs!!
                fix
            },
        )
        val vm = HomeViewModel(gateway = gateway, nowMs = { now }, sleep = { now += it })
        vm.onHomeShown()
        advanceUntilIdle()

        assertEquals(
            listOf("Starred", "Potential"),
            vm.uiState.value.nearestSections.map { it.title },
        )
        assertEquals(
            listOf("Near Starred", "Far Starred"),
            vm.uiState.value.nearestSections[0].places.map { it.place.name },
        )
        assertEquals(
            listOf("Near Potential"),
            vm.uiState.value.nearestSections[1].places.map { it.place.name },
        )
        assertEquals(
            listOf("Near Starred", "Far Starred", "Near Potential"),
            vm.uiState.value.nearestPlaces.map { it.place.name },
        )
    }

    @Test
    fun midSessionServerStallResetsHttpShowsStatusAndRetries() = runTest(testDispatcher) {
        var now = 1_796_000_000_000L
        val openFix = Fix(-37.8136, 144.9631, accuracyMeters = 8.0, timestampMs = now + 400L, source = FixSource.Current)
        var networkUp = false
        val gateway = FakeHomeGateway(
            initialAutoUpload = true,
            onAwaitFix = {
                now = openFix.timestampMs!!
                openFix
            },
            onReverseGeocode = { _, _ ->
                if (!networkUp) throw RuntimeException("network down")
                "Bourke St"
            },
            onUpload = { _, _ ->
                if (!networkUp) throw RuntimeException("network down")
            },
        )
        val vm = HomeViewModel(gateway = gateway, nowMs = { now }, sleep = { now += it })

        vm.onHomeShown()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.openUploadSucceeded)
        assertTrue(gateway.resetHttpCalls >= 1)
        val resetsAfterOpen = gateway.resetHttpCalls

        now = openFix.timestampMs!! + ServerReachability.SERVER_STALL_AFTER_MS + 1_000L
        val stalledFix = Fix(-37.8144, 144.9640, accuracyMeters = 7.0, timestampMs = now, source = FixSource.Current)
        vm.onFix(stalledFix)
        advanceUntilIdle()

        assertTrue(gateway.resetHttpCalls > resetsAfterOpen)
        assertEquals(ServerReachability.STALL_STATUS, vm.uiState.value.statusMessage)
        assertFalse(vm.uiState.value.openUploadSucceeded)

        networkUp = true
        now += 2_000L
        val recoveredFix = Fix(-37.8148, 144.9644, accuracyMeters = 6.0, timestampMs = now, source = FixSource.Current)
        vm.onFix(recoveredFix)
        advanceUntilIdle()

        assertEquals("Bourke St", vm.uiState.value.addressLabel)
        assertTrue(vm.uiState.value.openUploadSucceeded)
        assertTrue(vm.locationLine().contains(LocationDisplay.UPLOAD_OK_MARK))
        assertNull(vm.uiState.value.statusMessage)
    }

    @Test
    fun refreshResetsHttpTransportBeforeFreshResolve() = runTest(testDispatcher) {
        var now = 1_796_000_000_000L
        val openFix = Fix(-37.8136, 144.9631, accuracyMeters = 8.0, timestampMs = now + 300L, source = FixSource.Current)
        val refreshFix = Fix(-37.8150, 144.9650, accuracyMeters = 5.0, timestampMs = now + 9_000L, source = FixSource.Current)
        val queued = ArrayDeque(listOf(openFix, refreshFix))
        val gateway = FakeHomeGateway(
            initialAutoUpload = true,
            onAwaitFix = {
                val next = queued.removeFirst()
                now = next.timestampMs!!
                next
            },
            onReverseGeocode = { _, _ -> "Swanston St" },
        )
        val vm = HomeViewModel(gateway = gateway, nowMs = { now }, sleep = { now += it })

        vm.onHomeShown()
        advanceUntilIdle()
        val afterOpen = gateway.resetHttpCalls
        assertTrue(afterOpen >= 1)

        vm.refreshLocation()
        advanceUntilIdle()

        assertTrue(gateway.resetHttpCalls > afterOpen)
        assertTrue(vm.uiState.value.openUploadSucceeded)
        assertEquals("Swanston St (GPS ±5m) ✅", vm.locationLine())
    }

    @Test
    fun hungUploadIsCancelledByWatchdogOnLaterLease() = runTest(testDispatcher) {
        var now = 1_796_000_000_000L
        val openFix = Fix(-37.8136, 144.9631, accuracyMeters = 8.0, timestampMs = now + 400L, source = FixSource.Current)
        val hang = CompletableDeferred<Unit>()
        var uploadStarted = 0
        var uploadCompleted = 0
        val gateway = FakeHomeGateway(
            initialAutoUpload = true,
            onAwaitFix = {
                now = openFix.timestampMs!!
                openFix
            },
            onReverseGeocode = { _, _ -> throw RuntimeException("geocode down") },
            onUpload = { _, _ ->
                uploadStarted++
                if (uploadStarted == 1) {
                    hang.await()
                }
                uploadCompleted++
            },
        )
        val vm = HomeViewModel(gateway = gateway, nowMs = { now }, sleep = { now += it })

        vm.onHomeShown()
        advanceUntilIdle()
        assertEquals(1, uploadStarted)
        assertEquals(0, uploadCompleted)
        assertFalse(hang.isCompleted)

        now += 30_000L
        val laterFix = Fix(-37.8140, 144.9638, accuracyMeters = 6.0, timestampMs = now, source = FixSource.Current)
        vm.onFix(laterFix)
        advanceUntilIdle()

        assertTrue(uploadStarted >= 2)
        assertEquals(1, uploadCompleted)
        assertTrue(vm.uiState.value.openUploadSucceeded)
        assertTrue(gateway.resetHttpCalls >= 2)
    }
}
