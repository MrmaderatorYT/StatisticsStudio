package com.ccs.statisticstudio.autocomplete;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.ccs.statisticstudio.ui.autocomplete.DatasetCatalog;

import org.junit.Test;

public class DatasetCatalogTest {

    @Test
    public void assetFilesNameTheirDataset() {
        assertEquals("auto", DatasetCatalog.datasetName("auto.csv"));
        assertEquals("census", DatasetCatalog.datasetName("census.CSV"));
        assertNull(DatasetCatalog.datasetName("fonts"));
        assertNull(DatasetCatalog.datasetName(null));
    }

    @Test
    public void knownDatasetsAreDescribedInBothLanguages() {
        assertEquals("1978 Automobile Data", DatasetCatalog.describe("auto", false, "?"));
        assertEquals("Дані про автомобілі 1978 року", DatasetCatalog.describe("auto", true, "?"));
        assertEquals("dataset", DatasetCatalog.describe("mystery", false, "dataset"));
    }
}
