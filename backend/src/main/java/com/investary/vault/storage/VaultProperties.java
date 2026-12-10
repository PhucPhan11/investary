package com.investary.vault.storage;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotNull;

/**
 * @param root        notes root: {@code daily/}, {@code tickers/} and {@code themes/} folders of markdown files, copied
 *                    there by {@code scripts/import-notes.mjs}; must be outside the source tree
 * @param maxFileSize larger files are skipped by a sync
 * @param maxFiles    a sync stops reading after this many files
 */
@Validated
@ConfigurationProperties("investary.vault")
public record VaultProperties(@NotNull Path root, @DefaultValue("2MB") DataSize maxFileSize, @DefaultValue("5000") int maxFiles) {
}
