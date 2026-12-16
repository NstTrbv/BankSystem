import java.math.BigDecimal;

public class InsufficientFundsException extends Exception {
    public InsufficientFundsException(long accountId, BigDecimal balance, BigDecimal requested) {
        super("Недостаточно средств на счёте " + accountId
                + ": баланс " + balance + ", запрошено " + requested);
    }
}
