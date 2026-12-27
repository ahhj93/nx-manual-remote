@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package io.github.ahhj93.nxmanualremote

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import io.github.ahhj93.nxmanualremote.Phone.onMain
import io.github.ahhj93.nxmanualremote.cam.Copier
import io.github.ahhj93.nxmanualremote.cam.IOException
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Monitor
import io.github.ahhj93.nxmanualremote.cam.OutputStream
import io.github.ahhj93.nxmanualremote.cam.Worker
import io.github.ahhj93.nxmanualremote.cam.cut
import io.github.ahhj93.nxmanualremote.cam.readFile
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.play
import platform.AVKit.AVPlayerViewController
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSFileSize
import platform.Foundation.NSMutableArray
import platform.Foundation.NSNumber
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.dataWithBytes
import platform.Foundation.timeIntervalSince1970
import platform.Photos.PHAccessLevelReadWrite
import platform.Photos.PHAsset
import platform.Photos.PHAssetChangeRequest
import platform.Photos.PHAssetCollection
import platform.Photos.PHAssetCollectionChangeRequest
import platform.Photos.PHAssetCollectionSubtypeAlbumRegular
import platform.Photos.PHAssetCollectionTypeAlbum
import platform.Photos.PHAssetCreationRequest
import platform.Photos.PHAssetMediaTypeVideo
import platform.Photos.PHAssetResource
import platform.Photos.PHAssetResourceCreationOptions
import platform.Photos.PHAssetResourceManager
import platform.Photos.PHAssetResourceTypePhoto
import platform.Photos.PHAssetResourceTypeVideo
import platform.Photos.PHAuthorizationStatusAuthorized
import platform.Photos.PHAuthorizationStatusLimited
import platform.Photos.PHAuthorizationStatusNotDetermined
import platform.Photos.PHImageContentModeAspectFill
import platform.Photos.PHImageContentModeAspectFit
import platform.Photos.PHImageManager
import platform.Photos.PHImageRequestOptions
import platform.Photos.PHImageRequestOptionsDeliveryModeHighQualityFormat
import platform.Photos.PHImageRequestOptionsResizeModeFast
import platform.Photos.PHPhotoLibrary
import platform.UIKit.UIGraphicsPopContext
import platform.UIKit.UIGraphicsPushContext
import platform.UIKit.UIImage
import platform.UIKit.UIImageOrientation
import platform.posix.FILE
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fputs
import platform.posix.fwrite

/**
 * The photos and movies received from the camera: in the Photos app, in an album of their own.
 * What Photos does not take, or may not, goes to the folder of the app, which the Files app shows.
 */
internal object Store {
    private const val FOLDER = "NX Manual Remote"
    /** Before the name of what is in the folder of the app. */
    private const val FILE_ID = "file:"

    class Item(
        /** The one given by Photos, or FILE_ID and its name. */
        val id: String,
        val name: String,
        /** -1 when it is not known. */
        val size: Long,
        /** Milliseconds: when it arrived. */
        val time: Long,
        val movie: Boolean
    ) {
        val file: Boolean get() = id.startsWith(FILE_ID)

        override fun equals(other: Any?): Boolean = other is Item && other.id == id

        override fun hashCode(): Int = id.hashCode()
    }

    /** The newest first. Follows refresh(). */
    var items by mutableStateOf<List<Item>>(emptyList())
        private set
    /** The person did not let the app use Photos. */
    var refused by mutableStateOf(false)
        private set

    private val worker = Worker("store")
    private val images = Worker("large images")
    private val lock = Monitor()
    /** What was given to Photos, which does not tell it to an app that sees only a part of it. */
    private var given: ArrayList<Item>? = null
    private var parts = 0
    private val files get() = NSFileManager.defaultManager
    private val folder: String by lazy { made(Phone.documents() + "/Photos") }
    private val index: String by lazy { made(Phone.folder(NSApplicationSupportDirectory)) + "/photos" }

    /** A folder, which may not be there yet. */
    fun made(path: String): String {
        files.createDirectoryAtPath(path, true, null, null)
        return path
    }

    /** For the person: where the photos go. */
    fun where(): String = if (refused) tr("dans l'app Fichiers", "in the Files app") else tr("dans Photos", "in Photos")

    // ------------------------------------------------------------------------ permission

    private fun status(): Long = PHPhotoLibrary.authorizationStatusForAccessLevel(PHAccessLevelReadWrite)

    private fun allowed(): Boolean = status().let { it == PHAuthorizationStatusAuthorized || it == PHAuthorizationStatusLimited }

    /** Waits for the answer of the person when there is none yet. Not on the main thread. */
    private fun ask(): Boolean {
        if (status() == PHAuthorizationStatusNotDetermined) {
            val turn = Monitor()
            var answered = false
            PHPhotoLibrary.requestAuthorizationForAccessLevel(PHAccessLevelReadWrite) { _ ->
                turn.hold {
                    answered = true
                    turn.wake()
                }
            }
            turn.hold {
                while (!answered) {
                    turn.pause(1000)
                }
            }
            Log.d("photos: access ${status()}")
            refresh()
        }
        return allowed()
    }

    /** Before the camera has to wait for it. */
    fun prepare() {
        worker.execute { ask() }
    }

    // ------------------------------------------------------------------------------ list

    /** then: on the main thread, once items is right. */
    fun refresh(then: () -> Unit = {}) {
        worker.execute {
            autoreleasepool {
                val all = list()
                val no = status().let { it != PHAuthorizationStatusNotDetermined && !allowed() }
                onMain {
                    items = all
                    refused = no
                    then()
                }
            }
        }
    }

    private fun list(): List<Item> {
        val all = ArrayList<Item>()
        if (allowed()) {
            var known = lock.hold { ArrayList(given()) }
            if (known.isEmpty()) {
                adopt()
                known = lock.hold { ArrayList(given()) }
            }
            val there = HashSet<String>()
            for (a in assets(known.map { it.id })) {
                there.add(a.localIdentifier)
            }
            all.addAll(known.filter { it.id in there })
        }
        for (name in files.contentsOfDirectoryAtPath(folder, null) ?: emptyList<Any>()) {
            val file = name as? String ?: continue
            if (!file.startsWith(".")) {
                val about = files.attributesOfItemAtPath("$folder/$file", null)
                all.add(Item(FILE_ID + file, file, (about?.get(NSFileSize) as? NSNumber)?.longLongValue ?: -1,
                    ((about?.get(NSFileModificationDate) as? NSDate)?.timeIntervalSince1970 ?: 0.0).toLong() * 1000, isMovie(file)))
            }
        }
        return all.sortedWith { a, b -> if (a.time != b.time) b.time.compareTo(a.time) else b.name.compareTo(a.name) }
    }

    private fun isMovie(name: String): Boolean = name.lowercase().let { it.endsWith(".mp4") || it.endsWith(".avi") || it.endsWith(".mov") }

    /** With the lock. */
    private fun given(): ArrayList<Item> = given ?: ArrayList<Item>().also { all ->
        for (line in readFile(index)?.lineSequence() ?: emptySequence()) {
            val v = line.cut('\t')
            if (v.size == 5) {
                all.add(Item(v[0], v[1], v[2].toLongOrNull() ?: -1, v[3].toLongOrNull() ?: 0, v[4] == "movie"))
            }
        }
        given = all
    }

    private fun given(i: Item) = lock.hold {
        given().add(i)
        val f = fopen(index, "ab")
        if (f != null) {
            fputs("${i.id}\t${i.name}\t${i.size}\t${i.time}\t${if (i.movie) "movie" else "photo"}\n", f)
            fclose(f)
        }
        Unit
    }

    /** After the app was installed again it knows nothing, but the album is still there. */
    private fun adopt() {
        val from = album(false) ?: return
        val all = PHAsset.fetchAssetsInAssetCollection(from, null)
        for (i in 0 until all.count.toInt()) {
            val a = all.objectAtIndex(i.convert()) as? PHAsset ?: continue
            val file = PHAssetResource.assetResourcesForAsset(a).firstOrNull() as? PHAssetResource ?: continue
            given(Item(a.localIdentifier, file.originalFilename, -1, ((a.creationDate?.timeIntervalSince1970 ?: 0.0) * 1000).toLong(), a.mediaType == PHAssetMediaTypeVideo))
        }
        Log.d("photos: ${all.count} found again in the album")
    }

    private fun assets(ids: List<String>): List<PHAsset> {
        if (ids.isEmpty()) {
            return emptyList()
        }
        val found = PHAsset.fetchAssetsWithLocalIdentifiers(ids, null)
        return (0 until found.count.toInt()).mapNotNull { found.objectAtIndex(it.convert()) as? PHAsset }
    }

    // -------------------------------------------------------------------------- new ones

    /** For a photo or a movie of any size. Not on the main thread. */
    fun create(name: String, type: String): Copier.File {
        ask()
        return Part(name, type.startsWith("video/"))
    }

    /** then: whether it is on the phone. On the main thread. */
    fun save(name: String, jpeg: ByteArray, then: (Boolean) -> Unit) {
        worker.execute {
            var kept = false
            try {
                val f = create(name, "image/jpeg")
                try {
                    f.out().write(jpeg, 0, jpeg.size)
                    f.done()
                    kept = true
                } finally {
                    if (!kept) {
                        f.cancel()
                    }
                }
                Log.d("saved: $name")
            } catch (e: IOException) {
                Log.d("not saved: $name, ${e.message}")
            }
            onMain { then(kept) }
            refresh()
        }
    }

    private class Part(private val name: String, private val movie: Boolean) : Copier.File {
        private val path = NSTemporaryDirectory() + "part-" + lock.hold { ++parts } + name.substring(max(0, name.lastIndexOf('.')))
        private val file = FileOut(path)

        override fun out(): OutputStream = file

        override fun done() {
            file.end()
            autoreleasepool { keep(path, name, file.size, movie) }
        }

        override fun cancel() {
            file.close()
            files.removeItemAtPath(path, null)
        }
    }

    private fun keep(path: String, name: String, size: Long, movie: Boolean) {
        if (allowed()) {
            val id = give(path, name, movie)
            if (id != null) {
                given(Item(id, name, size, (NSDate().timeIntervalSince1970 * 1000).toLong(), movie))
                return
            }
        }
        val dot = name.lastIndexOf('.')
        var to = name
        var i = 2
        while (files.fileExistsAtPath("$folder/$to")) {
            to = name.substring(0, dot) + "-" + i++ + name.substring(dot)
        }
        if (!files.moveItemAtPath(path, "$folder/$to", null)) {
            throw IOException("no place for $name")
        }
        Log.d("photos: $name is in the folder of the app")
    }

    /** What Photos calls it from now on, or null when it did not take it. */
    private fun give(path: String, name: String, movie: Boolean): String? {
        val album = album(true)
        var id: String? = null
        val done = change("give $name") {
            val r = PHAssetCreationRequest.creationRequestForAsset()
            val o = PHAssetResourceCreationOptions()
            o.originalFilename = name
            o.shouldMoveFile = true
            r.addResourceWithType(if (movie) PHAssetResourceTypeVideo else PHAssetResourceTypePhoto, NSURL.fileURLWithPath(path), o)
            val made = r.placeholderForCreatedAsset
            id = made?.localIdentifier
            if (album != null && made != null) {
                PHAssetCollectionChangeRequest.changeRequestForAssetCollection(album)?.addAssets(array(made))
            }
        }
        return if (done) id else null
    }

    private fun array(what: Any): NSMutableArray = NSMutableArray().apply { addObject(what) }

    private fun change(what: String, block: () -> Unit): Boolean = memScoped {
        val error = alloc<ObjCObjectVar<NSError?>>()
        val done = PHPhotoLibrary.sharedPhotoLibrary().performChangesAndWait(block, error.ptr)
        if (!done) {
            Log.d("photos: $what, ${error.value?.domain} ${error.value?.code}")
        }
        done
    }

    /** Only an app that sees all the photos can have an album. */
    private fun album(make: Boolean): PHAssetCollection? {
        if (status() != PHAuthorizationStatusAuthorized) {
            return null
        }
        val all = PHAssetCollection.fetchAssetCollectionsWithType(PHAssetCollectionTypeAlbum, PHAssetCollectionSubtypeAlbumRegular, null)
        for (i in 0 until all.count.toInt()) {
            val a = all.objectAtIndex(i.convert()) as? PHAssetCollection
            if (a?.localizedTitle == FOLDER) {
                return a
            }
        }
        if (!make) {
            return null
        }
        var id: String? = null
        change("make the album") { id = PHAssetCollectionChangeRequest.creationRequestForAssetCollectionWithTitle(FOLDER).placeholderForCreatedAssetCollection.localIdentifier }
        return id?.let { PHAssetCollection.fetchAssetCollectionsWithLocalIdentifiers(listOf(it), null).firstObject as? PHAssetCollection }
    }

    // ------------------------------------------------------------------- one at a time

    /** Any thread but the main one. */
    fun small(i: Item, side: Int): ImageBitmap? = autoreleasepool { image(i, side, true)?.bitmap(side, true) }

    fun large(i: Item, most: Int, then: (ImageBitmap?) -> Unit) {
        images.execute {
            val b = autoreleasepool { image(i, most, false)?.bitmap(most, false) }
            onMain { then(b) }
        }
    }

    private fun image(i: Item, side: Int, fill: Boolean): UIImage? {
        if (i.file) {
            return if (i.movie) null else UIImage.imageWithContentsOfFile("$folder/${i.name}")
        }
        val asset = assets(listOf(i.id)).firstOrNull() ?: return null
        val o = PHImageRequestOptions()
        o.synchronous = true
        o.networkAccessAllowed = true
        o.deliveryMode = PHImageRequestOptionsDeliveryModeHighQualityFormat
        o.resizeMode = PHImageRequestOptionsResizeModeFast
        var found: UIImage? = null
        PHImageManager.defaultManager().requestImageForAsset(asset, CGSizeMake(side.toDouble(), side.toDouble()),
            if (fill) PHImageContentModeAspectFill else PHImageContentModeAspectFit, o) { image, _ -> found = image }
        return found
    }

    /** The whole file, for another app. then: on the main thread, null when it cannot be read. */
    fun original(i: Item, then: (NSURL?) -> Unit) {
        if (i.file) {
            then(NSURL.fileURLWithPath("$folder/${i.name}"))
            return
        }
        images.execute {
            val r = assets(listOf(i.id)).firstOrNull()?.let { PHAssetResource.assetResourcesForAsset(it).firstOrNull() } as? PHAssetResource
            val path = NSTemporaryDirectory() + i.name
            files.removeItemAtPath(path, null)
            val url = NSURL.fileURLWithPath(path)
            if (r == null) {
                onMain { then(null) }
            } else {
                PHAssetResourceManager.defaultManager().writeDataForAssetResource(r, url, null) { error -> onMain { then(if (error == null) url else null) } }
            }
        }
    }

    fun play(i: Item) {
        fun show(player: AVPlayer) {
            val v = AVPlayerViewController()
            v.player = player
            Phone.present(v)
            player.play()
        }
        if (i.file) {
            show(AVPlayer(NSURL.fileURLWithPath("$folder/${i.name}")))
            return
        }
        images.execute {
            assets(listOf(i.id)).firstOrNull()?.let { asset ->
                PHImageManager.defaultManager().requestPlayerItemForVideo(asset, null) { item, _ -> onMain { show(AVPlayer(item)) } }
            }
        }
    }

    /** Photos asks the person first. then: whether it is gone, on the main thread. */
    fun delete(i: Item, then: (Boolean) -> Unit) {
        worker.execute {
            val done = if (i.file) files.removeItemAtPath("$folder/${i.name}", null) else {
                val asset = assets(listOf(i.id)).firstOrNull()
                asset != null && change("delete") { PHAssetChangeRequest.deleteAssets(array(asset)) }
            }
            refresh { then(done) }
        }
    }
}

/** A new file. */
private class FileOut(path: String) : OutputStream() {
    private var f: CPointer<FILE>? = fopen(path, "wb") ?: throw IOException("no file")
    var size = 0L
        private set

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        val to = f ?: throw IOException("closed")
        if (len > 0 && b.usePinned { fwrite(it.addressOf(off), 1u, len.convert(), to) }.toInt() != len) {
            throw IOException("no room on the iPhone")
        }
        size += len
    }

    /** Once all of it is written. */
    fun end() {
        val was = f ?: return
        f = null
        if (fclose(was) != 0) {
            throw IOException("no room on the iPhone")
        }
    }

    override fun close() {
        f?.let { fclose(it) }
        f = null
    }
}

internal fun image(d: ByteArray): UIImage? = if (d.isEmpty()) null else UIImage.imageWithData(d.usePinned { NSData.dataWithBytes(it.addressOf(0), d.size.convert()) })

/** For an image that does not say itself how it was held. degrees: clockwise. */
internal fun UIImage.turned(degrees: Int): UIImage {
    val o = when (degrees) {
        90 -> UIImageOrientation.UIImageOrientationRight
        180 -> UIImageOrientation.UIImageOrientationDown
        270 -> UIImageOrientation.UIImageOrientationLeft
        else -> return this
    }
    return CGImage?.let { UIImage.imageWithCGImage(it, 1.0, o) } ?: this
}

/** For Compose: upright, and not larger than that. square: only its middle. */
internal fun UIImage.bitmap(most: Int, square: Boolean): ImageBitmap? {
    val across = size.useContents { width } * scale
    val down = size.useContents { height } * scale
    if (across < 1 || down < 1) {
        return null
    }
    val k = if (square) most / min(across, down) else min(1.0, most / max(across, down))
    val w = if (square) most else max(1, (across * k).roundToInt())
    val h = if (square) most else max(1, (down * k).roundToInt())
    val pixels = ByteArray(w * h * 4)
    pixels.usePinned {
        val space = CGColorSpaceCreateDeviceRGB()
        val c = CGBitmapContextCreate(it.addressOf(0), w.convert(), h.convert(), 8u, (w * 4).convert(), space, CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value)
        // UIKit counts from the top
        CGContextTranslateCTM(c, 0.0, h.toDouble())
        CGContextScaleCTM(c, 1.0, -1.0)
        UIGraphicsPushContext(c)
        drawInRect(CGRectMake((w - across * k) / 2, (h - down * k) / 2, across * k, down * k))
        UIGraphicsPopContext()
        CGContextRelease(c)
        CGColorSpaceRelease(space)
    }
    return Image.makeRaster(ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.PREMUL), pixels, w * 4).toComposeImageBitmap()
}
