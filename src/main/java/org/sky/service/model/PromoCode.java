package org.sky.service.model;

import org.sky.service.exception.InvalidPromoCodeException;

import java.time.LocalDate;
import java.util.regex.Pattern;

public class PromoCode {

    private static final Pattern CODE_PATTERN =
            Pattern.compile("\\S+", Pattern.UNICODE_CHARACTER_CLASS);

    private final String code;
    private final double discountPercent;
    private final LocalDate expirationDate;

    public PromoCode(String code, double discountPercent) {
        this(code, discountPercent, null);
    }

    public PromoCode(String code, double discountPercent, LocalDate expirationDate) {
        if (code == null || !CODE_PATTERN.matcher(code).matches()) {
            throw new InvalidPromoCodeException(
                    "Промокод должен быть непустым и без пробелов."
            );
        }
        if (!Double.isFinite(discountPercent)
                || discountPercent < 0 || discountPercent > 100) {
            throw new InvalidPromoCodeException(
                    "Скидка должна быть от 0 до 100 процентов."
            );
        }

        this.code = code;
        this.discountPercent = discountPercent;
        this.expirationDate = expirationDate;
    }

    public boolean isExpiredOn(LocalDate date) {
        return expirationDate != null && date.isAfter(expirationDate);
    }

    public String getCode() {
        return code;
    }

    public double getDiscountPercent() {
        return discountPercent;
    }

    public LocalDate getExpirationDate() {
        return expirationDate;
    }
}
