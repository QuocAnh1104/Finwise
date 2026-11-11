package com.finwise.service;

import com.finwise.config.AppProperties;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Lưu tệp trên đĩa (thư mục {@code app.storage-dir}): avatars/ (công khai), rag/ và reports/ (riêng tư).
 * Có thể thay bằng object storage tương thích S3 mà không đổi API.
 */
@Service
public class StorageService {

    private final Path root;

    public StorageService(AppProperties props) {
        this.root = Path.of(props.getStorageDir()).toAbsolutePath().normalize();
    }

    public String save(String folder, String name, byte[] content) {
        try {
            Path dir = root.resolve(folder);
            Files.createDirectories(dir);
            Path file = dir.resolve(name).normalize();
            if (!file.startsWith(root)) {
                throw new IllegalArgumentException("Đường dẫn không hợp lệ");
            }
            Files.write(file, content);
            return folder + "/" + name;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public byte[] read(String relativePath) {
        try {
            return Files.readAllBytes(resolve(relativePath));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public boolean exists(String relativePath) {
        return relativePath != null && Files.exists(resolve(relativePath));
    }

    public void delete(String relativePath) {
        if (relativePath == null) {
            return;
        }
        try {
            Files.deleteIfExists(resolve(relativePath));
        } catch (IOException ignored) {
            // tệp đã mất thì bỏ qua
        }
    }

    private Path resolve(String relativePath) {
        Path p = root.resolve(relativePath).normalize();
        if (!p.startsWith(root)) {
            throw new IllegalArgumentException("Đường dẫn không hợp lệ");
        }
        return p;
    }
}
