package com.shreenidhi.microfin.reports.export;

import java.util.function.Consumer;

/** Streaming row producer allowing chunked database reads without materialising whole sheets in memory. */
@FunctionalInterface
public interface RowSource {

    void forEach(Consumer<ExportRow> sink);
}
