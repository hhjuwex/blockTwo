package org.sky.service.model;

public class UserTent extends Tent {

    public UserTent(String name, double basePrice, String size) {
        super(name, basePrice, size);
    }

    public UserTent(String name, double basePrice) {
        super(name, basePrice);
    }

    @Override
    protected double calculatePriceBeforeDiscount() {

        double totalPrice = getPriceWithSize();

        for (SleepingBag bag : getAppliedBags()) {
            totalPrice += bag.getBasePrice();
        }

        return totalPrice;
    }
}