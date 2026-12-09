package org.sky.service.web.dto;

import org.sky.service.model.CorporateTent;
import org.sky.service.model.Rental;
import org.sky.service.model.Tent;

import java.util.List;

public record RentalResponse(String email, String phone, String name, String type, String size,
                             double basePrice, int tentsCount, double totalPrice, List<Bag> bags) {
    public record Bag(String name, double price) {
    }

    public static RentalResponse from(Rental rental) {
        Tent tent = rental.tent();
        String type = "USER";
        int tentsCount = 1;
        if (tent instanceof CorporateTent corporateTent) {
            type = "CORPORATE";
            tentsCount = corporateTent.getTentsCount();
        }
        List<Bag> bags = tent.getAppliedBags().stream()
                .map(bag -> new Bag(bag.getName(), bag.getBasePrice()))
                .toList();
        return new RentalResponse(rental.email(), rental.phone(), tent.getName(), type, tent.getSize(),
                tent.getBasePrice(), tentsCount, tent.calculateFinalPrice(), bags);
    }
}
