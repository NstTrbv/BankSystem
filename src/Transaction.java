import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record Transaction(
        Instant time,
        String type,
        long from,
        long to,
        BigDecimal amount,
        boolean success,
        String reason) {

    public Transaction {
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(type, "type");
        if (success) {
            Objects.requireNonNull(amount, "amount");
            if (amount.signum() <= 0) {
                throw new IllegalArgumentException(
                        "Сумма транзакции должна быть положительной");
            }
        }
    }

    public Transaction(Instant time, String type, long from, long to, BigDecimal amount) {
        this(time, type, from, to, amount, true, "");
    }

    public Transaction(
            Instant time,
            long from,
            long to,
            BigDecimal amount) {
        this(time, "ПЕРЕВОД", from, to, amount);
    }

    public String toString() {
        String status = success ? " | SUCCESS" : " | FAILED | Причина: " + reason;
        if ("ПОПОЛНЕНИЕ".equals(type)) {
            return time + ": " + type
                    + ", счёт " + to + ", сумма " + amount + status;
        }

        if ("СНЯТИЕ".equals(type)) {
            return time + ": " + type
                    + ", счёт " + from + ", сумма " + amount + status;
        }

        return time + ": " + type
                + ", " + from + " -> " + to
                + ", сумма " + amount + status;
    }
}
