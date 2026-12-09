package top.xoxoMerdian.storyweave.books

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.epub.EpubLayout
import org.readium.r2.shared.publication.presentation.presentation
import org.readium.r2.shared.publication.services.isRestricted
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.epub.EpubParser
import java.io.File
import java.net.URI
import java.util.zip.ZipFile

internal class EpubBooks(context: Context) {
    private val retriever = AssetRetriever(context.contentResolver, DefaultHttpClient())
    private val opener = PublicationOpener(EpubParser())

    suspend fun open(file: File): Publication {
        val asset = retriever.retrieve(file.toUrl()).getOrElse { throw BookException(ImportIssue.UNREADABLE) }
        val publication = try {
            opener.open(asset, allowUserInteraction = false).getOrElse { throw BookException(ImportIssue.UNREADABLE) }
        } catch (error: Exception) {
            asset.close()
            throw error
        }
        val issue = when {
            publication.isRestricted -> ImportIssue.PROTECTED
            publication.readingOrder.isEmpty() -> ImportIssue.UNREADABLE
            publication.metadata.presentation.layout == EpubLayout.FIXED -> ImportIssue.UNSUPPORTED_LAYOUT
            else -> null
        }
        if (issue != null) {
            publication.close()
            throw BookException(issue)
        }
        return publication
    }

    fun writeThumbnail(publication: Publication, source: File, destination: File) {
        val cover = publication.manifest.linkWithRel("cover") ?: return
        val coverPath = URI(cover.href.toString()).path?.trimStart('/') ?: return
        ZipFile(source).use { zip ->
            val entry = zip.getEntry(coverPath) ?: return
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, options) }
            if (options.outWidth <= 0 || options.outHeight <= 0) return

            var sampleSize = 1
            while (maxOf(options.outWidth, options.outHeight) / sampleSize > 320) sampleSize *= 2
            options.inJustDecodeBounds = false
            options.inSampleSize = sampleSize
            options.inPreferredConfig = Bitmap.Config.RGB_565
            val bitmap = zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, options) }
                ?: return
            try {
                destination.outputStream().buffered().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally {
                bitmap.recycle()
            }
        }
    }
}
