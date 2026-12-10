package org.sky.service.model;

public record Rental(String email, String phone, Tent tent, boolean paid) {
    public Rental(String email, String phone, Tent tent) {
        this(email, phone, tent, false);
    }
}
