package dev.silly.flight

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class FilePickerResultTest {
    private val first = Uri.parse("content://test.documents/card-one.png")
    private val second = Uri.parse("content://test.documents/card-two.png")

    private fun selection(vararg uris: Uri): Intent = Intent().apply {
        clipData = ClipData("Selected files", arrayOf("image/png"), ClipData.Item(uris.first())).also { clip ->
            uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        }
    }

    @Test fun singleCardReturnedOnlyInClipDataIsNotTreatedAsCancellation() {
        val result = selection(first)
        assertNull(result.data)
        assertArrayEquals(arrayOf(first), FilePickerResult.parse(Activity.RESULT_OK, result))
    }

    @Test fun multipleCardsKeepSelectionOrder() {
        assertArrayEquals(arrayOf(first, second), FilePickerResult.parse(Activity.RESULT_OK, selection(first, second)))
    }

    @Test fun ordinarySingleFileDataStillWorks() {
        assertArrayEquals(arrayOf(first), FilePickerResult.parse(Activity.RESULT_OK, Intent().setData(first)))
    }

    @Test fun fullSelectionTakesPriorityOverDataAndRemovesDuplicates() {
        val result = selection(first, second, first).setData(second)
        assertArrayEquals(arrayOf(first, second), FilePickerResult.parse(Activity.RESULT_OK, result))
    }

    @Test fun nonUriClipItemsAreIgnored() {
        val result = Intent().apply {
            clipData = ClipData.newPlainText("Not a file", "text").also { it.addItem(ClipData.Item(first)) }
        }
        assertArrayEquals(arrayOf(first), FilePickerResult.parse(Activity.RESULT_OK, result))
    }

    @Test fun clipWithoutFileUrisFallsBackToData() {
        val result = Intent().setData(first).apply { clipData = ClipData.newPlainText("text", "text") }
        assertArrayEquals(arrayOf(first), FilePickerResult.parse(Activity.RESULT_OK, result))
    }

    @Test fun cancellationNeverImportsAnIncludedFile() {
        assertNull(FilePickerResult.parse(Activity.RESULT_CANCELED, selection(first).setData(first)))
    }

    @Test fun missingResultsAndOtherResultCodesReturnNull() {
        assertNull(FilePickerResult.parse(Activity.RESULT_OK, null))
        assertNull(FilePickerResult.parse(Activity.RESULT_OK, Intent()))
        assertNull(FilePickerResult.parse(Activity.RESULT_OK, Intent().apply { clipData = ClipData.newPlainText("text", "text") }))
        assertNull(FilePickerResult.parse(Activity.RESULT_FIRST_USER, selection(first)))
    }
}
