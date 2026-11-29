package net.endiq.launcher.mirrors;

import androidx.annotation.Nullable;

import com.endiq.turtlelauncher.feature.download.ResumableDownload;
import com.endiq.turtlelauncher.feature.network.DualChannelNetwork;
import com.endiq.turtlelauncher.feature.log.Logging;
import com.endiq.turtlelauncher.setting.AllSettings;

import net.endiq.launcher.Tools;
import net.endiq.launcher.utils.DownloadUtils;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.MalformedURLException;
import java.util.Objects;

public class DownloadMirror {
    public static final int DOWNLOAD_CLASS_LIBRARIES = 0;
    public static final int DOWNLOAD_CLASS_METADATA = 1;
    public static final int DOWNLOAD_CLASS_ASSETS = 2;

    private static final String URL_PROTOCOL_TAIL = "://";
    private static final String[] MIRROR_BMCLAPI = {
            "https://bmclapi2.bangbang93.com/maven",
            "https://bmclapi2.bangbang93.com",
            "https://bmclapi2.bangbang93.com/assets"
    };

    /**
     * Download a file with the current mirror. If the file is missing on the mirror,
     * fall back to the official source - and, when the official source is the primary one,
     * fall back to BMCLAPI instead.
     * @param downloadClass Class of the download. Can either be DOWNLOAD_CLASS_LIBRARIES,
     *                      DOWNLOAD_CLASS_METADATA or DOWNLOAD_CLASS_ASSETS
     * @param urlInput The original (Mojang) URL for the download
     * @param outputFile The output file for the download
     * @param buffer The shared buffer
     * @param monitor The download monitor.
     */
    public static void downloadFileMirrored(int downloadClass, String urlInput, File outputFile,
                                            @Nullable byte[] buffer, Tools.DownloaderFeedback monitor) throws IOException {
        String primary = getMirrorMapping(downloadClass, urlInput);
        Exception failure;
        try {
            downloadOne(downloadClass, primary, outputFile, buffer, monitor);
            return;
        } catch (Exception e) {
            failure = e;
            Logging.w("DownloadMirror", "Download failed from " + primary, e);
        }
        // Second source. Official first is the default setting, so the launcher used to have no
        // retry at all in that case; BMCLAPI is what makes a filtered or congested mobile
        // connection finish the install instead of failing it.
        String secondary = Objects.equals(primary, urlInput)
                ? getBmclapiMapping(downloadClass, urlInput)
                : urlInput;
        if (secondary != null && !Objects.equals(secondary, primary)) {
            Logging.i("DownloadMirror", "Falling back to " + secondary);
            downloadOne(downloadClass, secondary, outputFile, buffer, monitor);
            return;
        }
        throw new IOException("Unable to download " + urlInput, failure);
    }

    /**
     * Download a file with the current mirror. If the file is missing on the mirror,
     * fall back to the official source.
     * @param downloadClass Class of the download. Can either be DOWNLOAD_CLASS_LIBRARIES,
     *                      DOWNLOAD_CLASS_METADATA or DOWNLOAD_CLASS_ASSETS
     * @param urlInput The original (Mojang) URL for the download
     * @param outputFile The output file for the download
     */
    public static void downloadFileMirrored(int downloadClass, String urlInput, File outputFile) throws IOException {
        downloadFileMirrored(downloadClass, urlInput, outputFile, null, (curr, max) -> { });
    }

    private static void downloadOne(int downloadClass, String url, File outputFile,
                                    @Nullable byte[] buffer, Tools.DownloaderFeedback monitor) throws IOException {
        // Range + resume pays off on the big files of an install (client jar, loader installers,
        // natives); the "parallel mod downloads" setting already says how many lanes the device
        // should use, so game files honour it too instead of adding a second switch. Hundreds of
        // asset objects and every metadata JSON stay on the plain path: their probe would cost
        // more than the transfer. ResumableDownload answers false for anything under 4 MB or
        // without range support, so the single stream below remains the fallback for every caller.
        if (downloadClass == DOWNLOAD_CLASS_LIBRARIES) {
            // Wi-Fi plus mobile data still gets first refusal: when both links are live, two links
            // beat four lanes on one. It returns false without touching outputFile when the split
            // does not apply.
            if (DualChannelNetwork.accelerate(url, outputFile, monitor::updateProgress)) {
                return;
            }
            if (ResumableDownload.tryDownload(url, outputFile,
                    AllSettings.getParallelModDownloads().getValue(), monitor)) {
                return;
            }
        }
        DownloadUtils.downloadFileMonitored(url, outputFile, buffer, monitor);
    }

    /**
     * Get the content length of a file on the current mirror. If the file is missing on the mirror,
     * or the mirror does not give out the length, request the length from the original source
     * @param downloadClass Class of the download. Can either be DOWNLOAD_CLASS_LIBRARIES,
     *                      DOWNLOAD_CLASS_METADATA or DOWNLOAD_CLASS_ASSETS
     * @param urlInput The original (Mojang) URL for the download
     * @return the length of the file denoted by the URL in bytes, or -1 if not available
     */
    public static long getContentLengthMirrored(int downloadClass, String urlInput) throws IOException {
        long length = DownloadUtils.getContentLength(getMirrorMapping(downloadClass, urlInput));
        if(length < 1) {
            Logging.w("DownloadMirror", "Unable to get content length from mirror");
            Logging.i("DownloadMirror", "Falling back to default source");
            return DownloadUtils.getContentLength(urlInput);
        }else {
            return length;
        }
    }

    /**
     * Download a file as a string from the current mirror. If the file does not exist on the mirror
     * or the mirror returns an invalid string, request the file from the original source
     * @param downloadClass Class of the download. Can either be DOWNLOAD_CLASS_LIBRARIES,
     *                      DOWNLOAD_CLASS_METADATA or DOWNLOAD_CLASS_ASSETS
     * @param urlInput The original (Mojang) URL for the download
     * @return the contents of the downloaded file as a String.
     */
    public static String downloadStringMirrored(int downloadClass, String urlInput) throws IOException{
        String resultString = null;
        try {
            resultString = DownloadUtils.downloadString(getMirrorMapping(downloadClass,urlInput));
        }catch (FileNotFoundException e) {
            Logging.w("DownloadMirror", "Failed to download string from mirror", e);
        }
        if(Tools.isValidString(resultString)) {
            return resultString;
        }else {
            Logging.w("DownloadMirror", "Downloaded string is invalid, falling back to default");
        }
        return DownloadUtils.downloadString(urlInput);
    }

    /**
     * Check if the current download source is a mirror and not an official source.
     * @return true if the source is a mirror, false otherwise
     */
    public static boolean isMirrored() {
        return !Objects.equals(AllSettings.getDownloadSource().getValue(), "default");
    }

    private static String[] getMirrorSettings() {
        switch (Objects.requireNonNull(AllSettings.getDownloadSource().getValue())) {
            case "bmclapi": return MIRROR_BMCLAPI;
            case "default":
            default:
                return null;
        }
    }

    private static String getMirrorMapping(int downloadClass, String mojangUrl) {
        if (getMirrorSettings() == null) return mojangUrl;
        String mapped = getBmclapiMapping(downloadClass, mojangUrl);
        return mapped == null ? mojangUrl : mapped;
    }

    /** The BMCLAPI address for a Mojang URL, or null when BMCLAPI does not mirror that path. */
    @Nullable
    private static String getBmclapiMapping(int downloadClass, String mojangUrl) {
        try {
            int urlTail = getBaseUrlTail(mojangUrl);
            String baseUrl = mojangUrl.substring(0, urlTail);
            String path = mojangUrl.substring(urlTail);
            switch(downloadClass) {
                case DOWNLOAD_CLASS_ASSETS:
                case DOWNLOAD_CLASS_METADATA:
                    return MIRROR_BMCLAPI[downloadClass] + path;
                case DOWNLOAD_CLASS_LIBRARIES:
                    if(!baseUrl.endsWith("libraries.minecraft.net")) return null;
                    return MIRROR_BMCLAPI[downloadClass] + path;
                default:
                    return null;
            }
        } catch (MalformedURLException e) {
            return null;
        }
    }

    private static int getBaseUrlTail(String wholeUrl) throws MalformedURLException{
        int protocolNameEnd = wholeUrl.indexOf(URL_PROTOCOL_TAIL);
        if(protocolNameEnd == -1)
            throw new MalformedURLException("No protocol, or non path-based URL");
        protocolNameEnd += URL_PROTOCOL_TAIL.length();
        int hostnameEnd = wholeUrl.indexOf('/', protocolNameEnd);
        if(protocolNameEnd >= wholeUrl.length() || hostnameEnd == protocolNameEnd)
            throw new MalformedURLException("No hostname");
        if(hostnameEnd == -1) hostnameEnd = wholeUrl.length();
        return hostnameEnd;
    }
}
