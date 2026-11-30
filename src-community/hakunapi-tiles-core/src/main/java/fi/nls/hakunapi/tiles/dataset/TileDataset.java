package fi.nls.hakunapi.tiles.dataset;

import java.util.List;
import java.util.Objects;

/**
 * A named set of tile dataset entries that together describe the tiles of a dataset.
 */
public record TileDataset(String id, List<TileDatasetEntry> entries) {

    public TileDataset {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(entries, "entries");
        entries = List.copyOf(entries);
    }
}
