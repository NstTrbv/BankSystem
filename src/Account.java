import java.math.BigDecimal;
import java.util.concurrent.locks.ReentrantLock;

public class Account {
    private final long id;
    private volatile BigDecimal balance;
    private final ReentrantLock lock = new ReentrantLock();

    public Account(long id, BigDecimal initialBalance) {
        if (id <= 0) {
            throw new IllegalArgumentException("ID счёта должен быть положительным");
        }
        if (initialBalance == null || initialBalance.signum() < 0) {
            throw new IllegalArgumentException("Начальный баланс не может быть отрицательным");
        }
        this.id = id;
        this.balance = initialBalance;
    }

    public long getId() { return id; }


    ReentrantLock getLock() { return lock; }


    public BigDecimal getBalance() { return balance; }


    public void deposit(BigDecimal amount) {
        checkPositive(amount);
        lock.lock();
        try {
            balance = balance.add(amount);
        } finally {
            lock.unlock();
        }
    }


    public void withdraw(BigDecimal amount) throws InsufficientFundsException {
        checkPositive(amount);
        lock.lock();
        try {
            if (balance.compareTo(amount) < 0) {
                throw new InsufficientFundsException(id, balance, amount);
            }
            balance = balance.subtract(amount);
        } finally {
            lock.unlock();
        }
    }

    private static void checkPositive(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Сумма должна быть положительной");
        }
    }
}
