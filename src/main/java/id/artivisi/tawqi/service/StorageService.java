package id.artivisi.tawqi.service;

import id.artivisi.tawqi.config.TawqiProperties;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.springframework.stereotype.Service;

/**
 * Local file storage under tawqi.storage.path. Paths stored in the database are relative
 * to the root: {year}/{month}/{documentCode}/{file} for documents,
 * appointment-sk/{sha256}.pdf for appointment SKs.
 */
@Service
public class StorageService {

    private final Path root;

    public StorageService(TawqiProperties properties) {
        this.root = Path.of(properties.storage().path()).toAbsolutePath().normalize();
    }

    public String store(String documentCode, String fileName, byte[] content) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        Path relativeDir = Path.of(String.valueOf(today.getYear()),
                String.format("%02d", today.getMonthValue()), documentCode);
        Path relative = relativeDir.resolve(fileName);
        Path dir = resolve(relativeDir.toString());
        Path target = resolve(relative.toString());
        try {
            Files.createDirectories(dir);
            Files.write(target, content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (IOException e) {
            throw new StorageUnavailableException("Failed to write " + target, e);
        }
        return relative.toString();
    }

    /**
     * Stores an appointment SK under {@code appointment-sk/<sha256>.pdf}. One SK often appoints
     * several officials: an existing file with the same hash is the same SK and is kept.
     */
    public String storeAppointmentSk(String sha256, byte[] content) {
        if (!sha256.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Not a SHA-256 hex digest: " + sha256);
        }
        Path relative = Path.of("appointment-sk", sha256 + ".pdf");
        Path directory = resolve("appointment-sk");
        Path target = directory.resolve(sha256 + ".pdf");
        try {
            Files.createDirectories(directory);
            if (!Files.exists(target)) {
                Files.write(target, content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            }
        } catch (IOException e) {
            throw new StorageUnavailableException("Failed to write " + target, e);
        }
        return relative.toString();
    }

    public byte[] read(String relativePath) {
        Path source = resolve(relativePath);
        try {
            return Files.readAllBytes(source);
        } catch (IOException e) {
            throw new StorageUnavailableException("Failed to read " + source, e);
        }
    }

    private Path resolve(String relativePath) {
        Path p = root.resolve(relativePath).normalize();
        if (!p.startsWith(root)) {
            throw new IllegalArgumentException("Storage path escapes root: " + relativePath);
        }
        return p;
    }

    public static class StorageUnavailableException extends UncheckedIOException {
        public StorageUnavailableException(String message, IOException cause) {
            super(message, cause);
        }
    }
}
