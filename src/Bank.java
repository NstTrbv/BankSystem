import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

public class Bank {
    private final Map<Long, Account> accounts = new ConcurrentHashMap<>();
    private final Queue<Transaction> journal = new ConcurrentLinkedQueue<>();
    private final AtomicLong nextId = new AtomicLong(1);

    public Bank(int accountCount, BigDecimal initialBalance) {
        if (accountCount <= 0) {
            throw new IllegalArgumentException(
                    "Количество счетов должно быть положительным");
        }

        if (initialBalance == null || initialBalance.signum() < 0) {
            throw new IllegalArgumentException(
                    "Начальный баланс не может быть отрицательным");
        }

        for (int i = 0; i < accountCount; i++) {
            createAccount(initialBalance);
        }
    }

    public Bank() {
    }

    public Account createAccount(BigDecimal initialBalance) {
        if (initialBalance == null || initialBalance.signum() < 0) {
            throw new IllegalArgumentException(
                    "Начальный баланс не может быть отрицательным");
        }

        long id = nextId.getAndIncrement();
        Account account = new Account(id, initialBalance);
        accounts.put(id, account);

        return account;
    }

    public Account getAccount(long id) {
        Account account = accounts.get(id);

        if (account == null) {
            throw new IllegalArgumentException("Нет счёта " + id);
        }

        return account;
    }

    public List<Account> getAccounts() {
        List<Account> result = new ArrayList<>(accounts.values());
        result.sort(Comparator.comparingLong(Account::getId));
        return result;
    }

    public int accountCount() {
        return accounts.size();
    }

    public void deposit(long accountId, BigDecimal amount) {
        try {
            Account account = getAccount(accountId);
            account.getLock().lock();
            try {
                account.deposit(amount);
                journal.add(new Transaction(
                        Instant.now(), "ПОПОЛНЕНИЕ", 0, accountId, amount));
            } finally {
                account.getLock().unlock();
            }
        } catch (IllegalArgumentException e) {
            journal.add(new Transaction(Instant.now(), "ПОПОЛНЕНИЕ",
                    0, accountId, amount, false, e.getMessage()));
            throw e;
        }
    }

    public void withdraw(long accountId, BigDecimal amount)
            throws InsufficientFundsException {
        try {
            Account account = getAccount(accountId);
            account.getLock().lock();
            try {
                account.withdraw(amount);
                journal.add(new Transaction(
                        Instant.now(), "СНЯТИЕ", accountId, 0, amount));
            } finally {
                account.getLock().unlock();
            }
        } catch (InsufficientFundsException | IllegalArgumentException e) {
            journal.add(new Transaction(Instant.now(), "СНЯТИЕ",
                    accountId, 0, amount, false, e.getMessage()));
            throw e;
        }
    }

    public void transfer(long fromId, long toId, BigDecimal amount)
            throws InsufficientFundsException {
        try {
            if (fromId == toId) {
                throw new IllegalArgumentException(
                        "Нельзя переводить на тот же счёт");
            }

            if (amount == null || amount.signum() <= 0) {
                throw new IllegalArgumentException(
                        "Сумма должна быть положительной");
            }

            Account from = getAccount(fromId);
            Account to = getAccount(toId);

            Account first = from.getId() < to.getId() ? from : to;
            Account second = first == from ? to : from;

            first.getLock().lock();

            try {
                second.getLock().lock();

                try {
                    from.withdraw(amount);
                    to.deposit(amount);

                    journal.add(new Transaction(
                            Instant.now(), "ПЕРЕВОД",
                            fromId, toId, amount));

                } finally {
                    second.getLock().unlock();
                }

            } finally {
                first.getLock().unlock();
            }
        } catch (InsufficientFundsException | IllegalArgumentException e) {
            journal.add(new Transaction(Instant.now(), "ПЕРЕВОД",
                    fromId, toId, amount, false, e.getMessage()));
            throw e;
        }
    }

    public BigDecimal totalBalance() {
        List<Account> sorted = getAccounts();

        sorted.forEach(a -> a.getLock().lock());

        try {
            BigDecimal sum = BigDecimal.ZERO;

            for (Account account : sorted) {
                sum = sum.add(account.getBalance());
            }

            return sum;

        } finally {
            for (int i = sorted.size() - 1; i >= 0; i--) {
                sorted.get(i).getLock().unlock();
            }
        }
    }

    public Queue<Transaction> getJournal() {
        return new ConcurrentLinkedQueue<>(journal);
    }

    public boolean noNegativeBalances() {
        return accounts.values().stream()
                .allMatch(a -> a.getBalance().signum() >= 0);
    }
}