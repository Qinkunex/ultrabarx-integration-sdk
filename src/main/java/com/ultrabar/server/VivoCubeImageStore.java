package com.ultrabar.server;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * 灵动魔方 A2UI 图片的本地存储：负责落盘、生成 HTTP 访问地址、按容量上限淘汰旧文件。
 * <p>
 * 目录内的文件由本类独占管理；{@link PluginServer} 把该目录映射到
 * {@code urlPrefix} 对应的 HTTP 路径即可对外提供访问。
 * <p>
 * 容量策略：写入前先按 {@code lastModified} 从旧到新删除，直到"现有总量 + 本次大小"不超过上限；
 * 单个文件本身超过上限时直接拒绝，不删除任何已有文件。
 */
final class VivoCubeImageStore {

    private final File dir;
    private final String urlPrefix;
    private final long maxTotalBytes;

    VivoCubeImageStore(File dir, String urlPrefix, long maxTotalBytes) {
        this.dir = dir;
        this.urlPrefix = urlPrefix;
        this.maxTotalBytes = maxTotalBytes;
    }

    long maxTotalBytes() {
        return maxTotalBytes;
    }

    /**
     * 保存图片并返回可访问 URL。
     *
     * @param imageId 图片资源 id，重复上传同一 id 表示覆盖
     * @param data    图片原始字节
     * @return 对外可访问的完整 URL
     * @throws IllegalArgumentException 单个文件超过容量上限
     * @throws IOException              目录创建或写盘失败
     */
    synchronized String save(String imageId, byte[] data) throws IOException {
        long size = data.length;
        if (maxTotalBytes > 0 && size > maxTotalBytes) {
            throw new IllegalArgumentException("image size " + size
                    + " exceeds storage limit " + maxTotalBytes);
        }
        ensureDir();
        File target = new File(dir, fileName(imageId, data));
        // 覆盖场景先删旧文件，避免同一份数据被重复计入容量
        if (target.exists() && !target.delete()) {
            throw new IOException("cannot overwrite " + target.getAbsolutePath());
        }
        evictOldestUntilFits(size);
        Files.write(target.toPath(), data);
        return toUrl(target.getName());
    }

    private void ensureDir() throws IOException {
        if (!dir.exists() && !dir.mkdirs() && !dir.exists()) {
            throw new IOException("cannot create image dir " + dir.getAbsolutePath());
        }
        if (!dir.isDirectory()) {
            throw new IOException("image storage is not a directory: " + dir.getAbsolutePath());
        }
    }

    /**
     * 按修改时间从旧到新删除文件，直到剩余总量加上 {@code incomingSize} 不超过上限。
     */
    private void evictOldestUntilFits(long incomingSize) throws IOException {
        if (maxTotalBytes <= 0) {
            return;
        }
        List<File> files = listFiles();
        long total = 0L;
        for (File f : files) {
            total += f.length();
        }
        // files 已按时间升序，从最早的开始删
        for (File f : files) {
            if (total + incomingSize <= maxTotalBytes) {
                break;
            }
            long len = f.length();
            if (f.delete()) {
                total -= len;
            }
        }
        if (total + incomingSize > maxTotalBytes) {
            throw new IOException("image storage limit " + maxTotalBytes
                    + " cannot be satisfied, remaining " + total);
        }
    }

    /** 目录内的普通文件，按 lastModified 升序（同一时间按文件名保证稳定）。 */
    private List<File> listFiles() {
        File[] all = dir.listFiles();
        if (all == null || all.length == 0) {
            return new ArrayList<File>();
        }
        List<File> files = new ArrayList<File>(Arrays.asList(all));
        files.sort(new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                int byTime = Long.compare(a.lastModified(), b.lastModified());
                return byTime != 0 ? byTime : a.getName().compareTo(b.getName());
            }
        });
        return files;
    }

    private String toUrl(String fileName) {
        if (urlPrefix == null || urlPrefix.trim().isEmpty()) {
            return fileName;
        }
        String prefix = urlPrefix.trim();
        while (prefix.endsWith("/")) {
            prefix = prefix.substring(0, prefix.length() - 1);
        }
        return prefix + "/" + fileName;
    }

    /** 文件名 = 安全化的 imageId + 按文件头识别的扩展名。 */
    static String fileName(String imageId, byte[] data) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < imageId.length(); i++) {
            char c = imageId.charAt(i);
            boolean safe = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.';
            sb.append(safe ? c : '_');
        }
        String base = sb.length() == 0 ? "image" : sb.toString();
        return base + extensionOf(data);
    }

    /** 按文件头识别图片格式，未知返回 .bin。 */
    static String extensionOf(byte[] data) {
        if (data == null || data.length < 4) {
            return ".bin";
        }
        int b0 = data[0] & 0xFF, b1 = data[1] & 0xFF, b2 = data[2] & 0xFF, b3 = data[3] & 0xFF;
        if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) {
            return ".png";
        }
        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) {
            return ".jpg";
        }
        if (b0 == 'G' && b1 == 'I' && b2 == 'F' && b3 == '8') {
            return ".gif";
        }
        if (b0 == 'R' && b1 == 'I' && b2 == 'F' && b3 == 'F') {
            return ".webp";
        }
        if (b0 == 'B' && b1 == 'M') {
            return ".bmp";
        }
        return ".bin";
    }
}
