package dev.progressionmaster.data;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Published price of a tier.
 *
 * @param items list of [item id, amount]
 * @param item  an item whose recipe decides the price
 * @param other a price in a currency that has no coin value
 */
public record Cost(@Nullable Double coins, @Nullable List<Ingredient> items, @Nullable String item, @Nullable String other) {
}
