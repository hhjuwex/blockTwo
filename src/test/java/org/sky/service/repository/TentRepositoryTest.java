package org.sky.service.repository;

import org.junit.jupiter.api.Test;
import org.sky.service.exception.DataAccessException;
import org.sky.service.model.PromoCode;
import org.sky.service.model.Rental;
import org.sky.service.model.SleepingBag;
import org.sky.service.model.UserTent;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TentRepositoryTest {
    @Test
    void shouldRestoreContactsBagsAndPrice() throws Exception {
        TentRepository repository = new TentRepository("jdbc:h2:mem:round_trip;DB_CLOSE_DELAY=-1");
        repository.initDatabase();
        String email = "client@example.test";
        String phone = "+79001112233";
        LocalDate expiration = LocalDate.now().plusDays(10);
        UserTent tent = new UserTent("Анна", 3000, "4-person");
        tent.addBag(new SleepingBag("Летний", 500));
        tent.addBag(new SleepingBag("Зимний", 700), true);
        tent.setAppliedPromo(new PromoCode("CAMP20", 20, expiration));

        // После чтения из H2 должны совпасть и состав заказа, и его итоговая цена.
        repository.save(new Rental(email, phone, tent));
        Rental saved = repository.findByEmail(email);

        assertEquals(email, saved.email());
        assertEquals(phone, saved.phone());
        assertInstanceOf(UserTent.class, saved.tent());
        assertEquals(List.of("Летний", "Зимний"),
                saved.tent().getAppliedBags().stream().map(SleepingBag::getName).toList());
        assertEquals(expiration, saved.tent().getAppliedPromo().getExpirationDate());
        assertEquals(tent.calculateFinalPrice(), saved.tent().calculateFinalPrice());
    }

    @Test
    void shouldRollBackRentalWhenABagCannotBeSaved() {
        TentRepository repository = new TentRepository("jdbc:h2:mem:rollback;DB_CLOSE_DELAY=-1");
        repository.initDatabase();
        String email = "rollback@example.test";
        UserTent tent = new UserTent("Пётр", 2000);
        tent.addBag(new SleepingBag("Летний", 500));
        tent.addBag(new SleepingBag("x".repeat(256), 300));

        // Второй спальник не влезает в столбец, поэтому самой аренды в базе тоже быть не должно.
        assertThrows(DataAccessException.class,
                () -> repository.save(new Rental(email, "+79001112233", tent)));
        assertNull(repository.findByEmail(email));
    }
}
