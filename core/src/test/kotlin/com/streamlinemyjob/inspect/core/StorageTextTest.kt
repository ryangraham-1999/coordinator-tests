package com.streamlinemyjob.inspect.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** Designs/stage-2-camera.md 4.8's worked examples through `Photos.formatBytes` and the storage report's lines, and 4.7's delete texts (S2.7). */
class StorageTextTest {
    @Test
    fun formatBytesWorkedExamplesOfSection48() {
        assertEquals("0.6 MB", Photos.formatBytes(640_000))
        assertEquals("7.7 MB", Photos.formatBytes(7_654_321))
        assertEquals("1.23 GB", Photos.formatBytes(1_234_567_890))
        assertEquals("1.00 GB", Photos.formatBytes(999_950_000))
        assertEquals("41.20 GB", Photos.formatBytes(41_204_000_000))
        // The edges of the rounding: half-up at one decimal in MB, two in GB.
        assertEquals("999.9 MB", Photos.formatBytes(999_949_999))
        assertEquals("0.1 MB", Photos.formatBytes(50_000))
        assertEquals("0.0 MB", Photos.formatBytes(49_999))
        assertEquals("1.00 GB", Photos.formatBytes(1_000_000_000))
        assertEquals("1.01 GB", Photos.formatBytes(1_005_000_000))
        assertEquals("1.00 GB", Photos.formatBytes(1_004_999_999))
    }

    @Test
    fun theStorageLinesFollowTheWorkedExamples() {
        assertEquals("No photos yet", Photos.storagePhotosText(0, 0))
        assertEquals("1 photo, 0.6 MB", Photos.storagePhotosText(1, 640_000))
        assertEquals("12 photos, 7.7 MB", Photos.storagePhotosText(12, 7_654_321))
        assertEquals("1,500 photos, 1.23 GB", Photos.storagePhotosText(1_500, 1_234_567_890))
        assertEquals("41.20 GB free on the phone", Photos.storageFreeText(41_204_000_000))
        assertEquals("2 missing", Photos.storageMissingText(2))
        assertEquals("1 other file in the folder", Photos.storageUnknownText(1))
        assertEquals("3 other files in the folder", Photos.storageUnknownText(3))
        assertEquals("1,234 other files in the folder", Photos.storageUnknownText(1_234))
        assertEquals("4 saved smaller to fit", Photos.storageReducedText(4))
    }

    @Test
    fun commasGoInGroupsOfThree() {
        assertEquals("0", Photos.withCommas(0))
        assertEquals("999", Photos.withCommas(999))
        assertEquals("1,000", Photos.withCommas(1000))
        assertEquals("12,345", Photos.withCommas(12_345))
        assertEquals("1,234,567", Photos.withCommas(1_234_567))
    }

    @Test
    fun deleteTextsLeaveTheVehiclePhotoClauseOutWithNoPhotos() {
        assertEquals("Delete AB12 CDE?", DeleteText.vehicleTitle("AB12 CDE"))
        assertEquals("This deletes 2 inspections and 7 findings.", DeleteText.vehicleBody(2, 7, 0))
        assertEquals("This deletes 1 inspection and 1 finding.", DeleteText.vehicleBody(1, 1, 0))
        assertEquals("This deletes 2 inspections, 7 findings and 1 photo.", DeleteText.vehicleBody(2, 7, 1))
        assertEquals("This deletes 1 inspection, 1 finding and 12 photos.", DeleteText.vehicleBody(1, 1, 12))
        assertEquals("This deletes 0 inspections and 0 findings.", DeleteText.vehicleBody(0, 0, 0))
    }

    @Test
    fun deleteTextsOfAnInspectionAndAFinding() {
        assertEquals("This deletes 7 findings.", DeleteText.inspectionBody(7, 0))
        assertEquals("This deletes 1 finding.", DeleteText.inspectionBody(1, 0))
        assertEquals("This deletes 1 finding and 1 photo.", DeleteText.inspectionBody(1, 1))
        assertEquals("This deletes 7 findings and 20 photos.", DeleteText.inspectionBody(7, 20))
        assertEquals(null, DeleteText.findingBody(0))
        assertEquals("This deletes 1 photo.", DeleteText.findingBody(1))
        assertEquals("This deletes 3 photos.", DeleteText.findingBody(3))
    }
}
