package io.quarkiverse.mutationtesting.it;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class DiscountService {

    public int discountPercent(int quantity) {
        if (quantity < 0) {
            throw new IllegalArgumentException("quantity must not be negative");
        }
        if (quantity >= 100) {
            return 20;
        }
        if (quantity >= 10) {
            return 10;
        }
        return 0;
    }

    public long priceInCents(long unitPriceInCents, int quantity) {
        long gross = unitPriceInCents * quantity;
        return gross - gross * discountPercent(quantity) / 100;
    }
}
