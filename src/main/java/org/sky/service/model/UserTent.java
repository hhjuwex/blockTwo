package org.sky.service.model;

import lombok.ToString;
import lombok.experimental.SuperBuilder;

@ToString(callSuper = true)
@SuperBuilder
public class UserTent extends Tent {

    public UserTent(String name, double basePrice, String size) {
        super(name, basePrice, size);
    }

    public UserTent(String name, double basePrice) {
        super(name, basePrice);
    }

    @Override
    protected double calculatePriceBeforeDiscount() {
        return getPriceWithSize() + calculateBagsTotal();
    }
}
