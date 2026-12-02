package org.sky.service.model;

import lombok.Builder;
import lombok.Getter;
import lombok.ToString;
import org.sky.service.exception.InvalidPromoCodeException;

import java.time.LocalDate;
import java.util.regex.Pattern;

@Getter
@ToString
public class PromoCode {

    private static final Pattern CODE_PATTERN =
            Pattern.compile("\\S+", Pattern.UNICODE_CHARACTER_CLASS);

    private final String code;
    private double discountPercent;
    private final LocalDate expirationDate;

    public PromoCode(String code, double discountPercent) {
        this(code, discountPercent, null);
    }

    @Builder
    public PromoCode(String code, double discountPercent, LocalDate expirationDate) {
        if (code == null || !CODE_PATTERN.matcher(code).matches()) {
            throw new InvalidPromoCodeException(
                    "Промокод должен быть непустым и без пробелов."
            );
        }

        this.code = code;
        this.discountPercent = validateDiscount(discountPercent);
        this.expirationDate = expirationDate;
    }

    public boolean isExpiredOn(LocalDate date) {
        return expirationDate != null && date.isAfter(expirationDate);
    }

    public void setDiscountPercent(double discountPercent) {
        this.discountPercent = validateDiscount(discountPercent);
    }

    private static double validateDiscount(double discountPercent) {
        if (!Double.isFinite(discountPercent)
                || discountPercent < 0 || discountPercent > 100) {
            throw new InvalidPromoCodeException(
                    "Скидка должна быть от 0 до 100 процентов."
            );
        }
        return discountPercent;
    }
}
