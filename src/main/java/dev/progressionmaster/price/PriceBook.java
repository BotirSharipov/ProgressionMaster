package dev.progressionmaster.price;

import java.util.Map;

/** Immutable market snapshot. Times are epoch millis of the source data, 0 when never loaded. */
public record PriceBook(Map<String, Double> bazaar, long bazaarAt, Map<String, Double> lowestBin, long lowestBinAt) {
	public static final PriceBook EMPTY = new PriceBook(Map.of(), 0, Map.of(), 0);

	public PriceBook {
		bazaar = Map.copyOf(bazaar);
		lowestBin = Map.copyOf(lowestBin);
	}

	public PriceBook withBazaar(Map<String, Double> prices, long at) {
		return new PriceBook(prices, at, lowestBin, lowestBinAt);
	}

	public PriceBook withLowestBin(Map<String, Double> prices, long at) {
		return new PriceBook(bazaar, bazaarAt, prices, at);
	}
}
