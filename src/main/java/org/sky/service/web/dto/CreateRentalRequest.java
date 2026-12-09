package org.sky.service.web.dto;

import java.util.List;

// Поля входного JSON. Палатку из этих данных собирает контроллер.
public record CreateRentalRequest(String email, String phone, String name, String type,
                                  String size, double basePrice, int tentsCount, List<Bag> bags) {
    public record Bag(String name, double price) {
    }
}
