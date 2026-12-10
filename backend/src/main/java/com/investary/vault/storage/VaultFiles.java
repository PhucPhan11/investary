package com.investary.vault.storage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import org.springframework.stereotype.Component;

import com.investary.common.storage.StorageException;
import com.investary.vault.domain.VaultNoteKind;

/**
 * Reads markdown notes below the notes root. Only regular {@code .md} files in the {@code daily/}, {@code tickers/} and
 * {@code themes/} folders are read; symbolic links, hidden folders, other files and files over the size limit are skipped,
 * and every path is checked to stay inside the root. Paths are never returned to API clients.
 */
@Component
public class VaultFiles {

    private final VaultProperties properties;

    public VaultFiles(VaultProperties properties) {
        this.properties = properties;
    }

    public boolean rootExists() {
        return Files.isDirectory(properties.root(), LinkOption.NOFOLLOW_LINKS);
    }

    /**
     * @return the notes below the root, sorted by relative path; empty when the root does not exist
     */
    public Listing list() {
        Path root = properties.root().toAbsolutePath().normalize();
        if (!rootExists()) {
            return new Listing(List.of(), 0);
        }
        List<NoteFile> files = new ArrayList<>();
        int skipped = 0;
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path path : walk.sorted().toList()) {
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                Path relative = root.relativize(path.toAbsolutePath().normalize());
                String name = relative.toString().replace('\\', '/');
                if (relative.startsWith("..") || name.startsWith("/") || hidden(name)
                        || !name.toLowerCase(Locale.ROOT).endsWith(".md") || VaultNoteKind.ofPath(name).isEmpty()) {
                    continue;
                }
                if (files.size() >= properties.maxFiles() || Files.size(path) > properties.maxFileSize().toBytes()) {
                    skipped++;
                    continue;
                }
                files.add(new NoteFile(name, path));
            }
        } catch (IOException | UncheckedIOException e) {
            throw new StorageException("Failed to list the notes folder", e);
        }
        return new Listing(List.copyOf(files), skipped);
    }

    public byte[] read(NoteFile file) {
        try {
            return Files.readAllBytes(file.path());
        } catch (IOException e) {
            throw new StorageException("Failed to read a note", e);
        }
    }

    private static boolean hidden(String relativePath) {
        for (String segment : relativePath.split("/")) {
            if (segment.startsWith(".")) {
                return true;
            }
        }
        return false;
    }

    /**
     * @param relativePath path below the root with forward slashes; internal, never sent to clients
     */
    public record NoteFile(String relativePath, Path path) {
    }

    /**
     * @param skipped files left out because they are too large or over the file limit
     */
    public record Listing(List<NoteFile> files, int skipped) {
    }
}
