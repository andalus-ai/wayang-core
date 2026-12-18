package tech.kayys.wayang.core.packagevalidation;

import java.util.List;

/** Immutable, schema-validated package index. */
public record PluginPackageIndex(
        String apiVersion,
        String kind,
        String pluginId,
        String pluginVersion,
        String manifestPath,
        List<FileEntry> files) {

    public PluginPackageIndex {
        files = List.copyOf(files);
    }

    public record FileEntry(String path, long size, String sha256) { }
}
