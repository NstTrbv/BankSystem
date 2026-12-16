import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class BankTests {

    private static final BigDecimal THOUSAND = new BigDecimal("1000");
    private static int passed = 0;
    private static final List<String> failures = new ArrayList<>();
    @FunctionalInterface
    interface TestBody { void run() throws Exception; }

    static void test(String name, TestBody body) {
        try {
            body.run();
            passed++;
            System.out.println("  [OK]   " + name);
        } catch (Throwable t) {
            failures.add(name + " -> " + t);
            System.out.println("  [FAIL] " + name + " -> " + t);
        }
    }

    static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    static void checkEq(BigDecimal expected, BigDecimal actual, String msg) {
        if (expected.compareTo(actual) != 0) {
            throw new AssertionError(msg + ": ожидалось " + expected + ", получено " + actual);
        }
    }

    static <T extends Throwable> void checkThrows(Class<T> type, TestBody body, String msg) {
        try {
            body.run();
        } catch (Throwable t) {
            if (type.isInstance(t)) return;
            throw new AssertionError(msg + ": ожидалось " + type.getSimpleName() + ", получено " + t);
        }
        throw new AssertionError(msg + ": исключение не выброшено");
    }

    static BigDecimal bd(long v) { return BigDecimal.valueOf(v); }


    static boolean runParallel(int threads, Runnable task, int timeoutSec) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                try {
                    startGate.await();
                    task.run();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
        }
        pool.shutdown();
        startGate.countDown();
        boolean done = pool.awaitTermination(timeoutSec, TimeUnit.SECONDS);
        if (!done) {
            pool.shutdownNow();
            return false;
        }
        for (Future<?> future : futures) {
            future.get();
        }
        return true;
    }
    public static void main(String[] args) throws Exception {
        System.out.println("Account:");
        accountTests();
        System.out.println("Transaction:");
        transactionTests();
        System.out.println("Bank (функциональные):");
        bankFunctionalTests();
        System.out.println("Конкурентные:");
        concurrencyTests();

        System.out.println("\nПройдено: " + passed + ", провалено: " + failures.size());
        failures.forEach(f -> System.out.println("  ПРОВАЛ: " + f));
        System.exit(failures.isEmpty() ? 0 : 1);
    }
    static void accountTests() {
        test("deposit увеличивает баланс", () -> {
            Account a = new Account(1, THOUSAND);
            a.deposit(bd(250));
            checkEq(bd(1250), a.getBalance(), "баланс");
        });
        test("withdraw уменьшает баланс", () -> {
            Account a = new Account(1, THOUSAND);
            a.withdraw(bd(300));
            checkEq(bd(700), a.getBalance(), "баланс");
        });
        test("withdraw ровно всего баланса допустим (граница)", () -> {
            Account a = new Account(1, THOUSAND);
            a.withdraw(THOUSAND);
            checkEq(BigDecimal.ZERO, a.getBalance(), "баланс");
        });
        test("withdraw больше баланса -> InsufficientFundsException, баланс не изменён", () -> {
            Account a = new Account(1, THOUSAND);
            checkThrows(InsufficientFundsException.class, () -> a.withdraw(bd(1001)), "withdraw");
            checkEq(THOUSAND, a.getBalance(), "баланс после отказа");
        });
        test("отрицательная и нулевая сумма отклоняются", () -> {
            Account a = new Account(1, THOUSAND);
            checkThrows(IllegalArgumentException.class, () -> a.deposit(bd(-5)), "deposit -5");
            checkThrows(IllegalArgumentException.class, () -> a.deposit(BigDecimal.ZERO), "deposit 0");
            checkThrows(IllegalArgumentException.class, () -> a.withdraw(bd(-5)), "withdraw -5");
            checkThrows(IllegalArgumentException.class, () -> a.deposit(null), "deposit null");
        });
        test("отрицательный начальный баланс запрещён", () ->
                checkThrows(IllegalArgumentException.class, () -> new Account(1, bd(-1)), "конструктор"));
        test("BigDecimal: 0.1 + 0.2 == 0.3 точно (в отличие от double)", () -> {
            Account a = new Account(1, new BigDecimal("0.1"));
            a.deposit(new BigDecimal("0.2"));
            checkEq(new BigDecimal("0.3"), a.getBalance(), "0.1+0.2");
        });
        test("compareTo vs equals: 1000 и 1000.00 равны по compareTo, но не по equals", () -> {
            BigDecimal x = new BigDecimal("1000"), y = new BigDecimal("1000.00");
            check(x.compareTo(y) == 0, "compareTo должен вернуть 0");
            check(!x.equals(y), "equals учитывает scale");
        });
    }
    static void transactionTests() {
        test("record: доступ к компонентам и equals по значению", () -> {
            Instant now = Instant.now();
            Transaction t1 = new Transaction(now, 1, 2, bd(10));
            Transaction t2 = new Transaction(now, 1, 2, bd(10));
            check(t1.from() == 1 && t1.to() == 2, "from/to");
            check(t1.equals(t2) && t1.hashCode() == t2.hashCode(), "equals/hashCode");
        });
        test("record: валидация (null, неположительная сумма)", () -> {
            checkThrows(NullPointerException.class, () -> new Transaction(null, 1, 2, bd(1)), "time=null");
            checkThrows(NullPointerException.class, () -> new Transaction(Instant.now(), 1, 2, null), "amount=null");
            checkThrows(IllegalArgumentException.class, () -> new Transaction(Instant.now(), 1, 2, bd(0)), "amount=0");
        });
        test("record: все поля final (иммутабельность)", () -> {
            for (var f : Transaction.class.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                check(java.lang.reflect.Modifier.isFinal(f.getModifiers()), "поле не final: " + f.getName());
            }
        });
    }
    static void bankFunctionalTests() {
        test("transfer перемещает деньги и пишет запись в журнал", () -> {
            Bank bank = new Bank(3, THOUSAND);
            bank.transfer(1, 2, bd(100));
            checkEq(bd(900), bank.getAccount(1).getBalance(), "отправитель");
            checkEq(bd(1100), bank.getAccount(2).getBalance(), "получатель");
            checkEq(bd(1000), bank.getAccount(3).getBalance(), "посторонний счёт");
            check(bank.getJournal().size() == 1, "размер журнала");
            Transaction t = bank.getJournal().peek();
            check(t.from() == 1 && t.to() == 2 && t.amount().compareTo(bd(100)) == 0, "содержимое записи");
        });
        test("transfer в обратном направлении (id отправителя > id получателя)", () -> {
            Bank bank = new Bank(3, THOUSAND);
            bank.transfer(3, 1, bd(40));
            checkEq(bd(960), bank.getAccount(3).getBalance(), "отправитель");
            checkEq(bd(1040), bank.getAccount(1).getBalance(), "получатель");
        });
        test("transfer при нехватке средств: балансы сохранены, отказ в журнале", () -> {
            Bank bank = new Bank(2, THOUSAND);
            checkThrows(InsufficientFundsException.class, () -> bank.transfer(1, 2, bd(1001)), "transfer");
            checkEq(THOUSAND, bank.getAccount(1).getBalance(), "отправитель");
            checkEq(THOUSAND, bank.getAccount(2).getBalance(), "получатель не получил деньги");
            check(bank.getJournal().size() == 1, "одна запись отказа");
            check(!bank.getJournal().peek().success(), "ожидается отказ");
        });
        test("transfer всего баланса допустим", () -> {
            Bank bank = new Bank(2, THOUSAND);
            bank.transfer(1, 2, THOUSAND);
            checkEq(BigDecimal.ZERO, bank.getAccount(1).getBalance(), "отправитель");
            checkEq(bd(2000), bank.getAccount(2).getBalance(), "получатель");
        });
        test("transfer на тот же счёт, неверная сумма, неизвестный счёт -> IAE", () -> {
            Bank bank = new Bank(2, THOUSAND);
            checkThrows(IllegalArgumentException.class, () -> bank.transfer(1, 1, bd(1)), "тот же счёт");
            checkThrows(IllegalArgumentException.class, () -> bank.transfer(1, 2, bd(0)), "сумма 0");
            checkThrows(IllegalArgumentException.class, () -> bank.transfer(1, 2, bd(-1)), "сумма < 0");
            checkThrows(IllegalArgumentException.class, () -> bank.transfer(1, 99, bd(1)), "нет счёта 99");
            check(bank.getJournal().size() == 4, "четыре записи отказа");
            check(bank.getJournal().stream().noneMatch(Transaction::success), "ожидаются отказы");
        });
        test("журнал пополнений и снятий: успехи и отказы", () -> {
            Bank bank = new Bank(1, THOUSAND);
            bank.deposit(1, bd(50));
            bank.withdraw(1, bd(20));
            checkThrows(IllegalArgumentException.class, () -> bank.deposit(1, bd(0)), "нулевая сумма");
            checkThrows(IllegalArgumentException.class, () -> bank.deposit(99, bd(1)), "нет счёта");
            checkThrows(InsufficientFundsException.class, () -> bank.withdraw(1, bd(2000)), "нехватка средств");
            checkThrows(IllegalArgumentException.class, () -> bank.withdraw(1, bd(-1)), "отрицательная сумма");
            check(bank.getJournal().size() == 6, "все операции в журнале");
            check(bank.getJournal().stream().filter(Transaction::success).count() == 2, "два успеха");
            check(bank.getJournal().stream().filter(t -> !t.success()).allMatch(t -> t.reason() != null && !t.reason().isBlank()), "причины отказов");
            checkEq(bd(1030), bank.totalBalance(), "баланс");
        });
        test("totalBalance = число счетов * начальный баланс", () -> {
            Bank bank = new Bank(15, THOUSAND);
            checkEq(bd(15000), bank.totalBalance(), "сумма");
            check(bank.accountCount() == 15, "число счетов");
        });
        test("после перевода замки освобождены (нет утечки блокировок)", () -> {
            Bank bank = new Bank(2, THOUSAND);
            bank.transfer(1, 2, bd(10));
            try { bank.transfer(1, 2, bd(5000)); } catch (InsufficientFundsException ignored) { }
            for (long id = 1; id <= 2; id++) {
                check(!bank.getAccount(id).getLock().isLocked(), "замок счёта " + id + " не освобождён");
            }
        });
    }
    static void concurrencyTests() {
        test("100 потоков x 1000 deposit(1) -> ровно 100000 (нет потерянных обновлений)", () -> {
            Account a = new Account(1, BigDecimal.ZERO);
            check(runParallel(100, () -> { for (int i = 0; i < 1000; i++) a.deposit(BigDecimal.ONE); }, 60),
                    "таймаут");
            checkEq(bd(100_000), a.getBalance(), "баланс");
        });

        test("гонка check-then-act: баланс 100, 50 потоков снимают по 10 -> успешны ровно 10", () -> {
            Account a = new Account(1, bd(100));
            AtomicInteger ok = new AtomicInteger();
            check(runParallel(50, () -> {
                try { a.withdraw(bd(10)); ok.incrementAndGet(); }
                catch (InsufficientFundsException ignored) { }
            }, 30), "таймаут");
            check(ok.get() == 10, "успешных снятий " + ok.get() + ", ожидалось 10");
            checkEq(BigDecimal.ZERO, a.getBalance(), "баланс не должен быть отрицательным");
        });

        test("DEADLOCK: встречные переводы 1<->2 из 100 потоков завершаются за таймаут", () -> {
            Bank bank = new Bank(2, bd(1_000_000));
            AtomicInteger n = new AtomicInteger();
            boolean done = runParallel(100, () -> {
                boolean forward = (n.getAndIncrement() % 2 == 0);
                for (int i = 0; i < 2000; i++) {
                    try {
                        if (forward) bank.transfer(1, 2, BigDecimal.ONE);
                        else bank.transfer(2, 1, BigDecimal.ONE);
                    } catch (InsufficientFundsException e) { throw new AssertionError(e); }
                }
            }, 30);
            check(done, "таймаут: вероятная взаимная блокировка");
            checkEq(bd(2_000_000), bank.totalBalance(), "сумма");
        });

        test("DEADLOCK: циклические переводы по кольцу 1->2->3->...->N->1", () -> {
            int n = 10;
            Bank bank = new Bank(n, bd(1_000_000));
            AtomicInteger idx = new AtomicInteger();
            boolean done = runParallel(n, () -> {
                long from = idx.getAndIncrement() % n + 1;
                long to = from % n + 1;
                for (int i = 0; i < 3000; i++) {
                    try { bank.transfer(from, to, BigDecimal.ONE); }
                    catch (InsufficientFundsException e) { throw new AssertionError(e); }
                }
            }, 30);
            check(done, "таймаут: вероятная взаимная блокировка");
            checkEq(bd(10_000_000), bank.totalBalance(), "сумма");
        });

        test("стресс (сценарий Main): сумма сохранена, нет минуса, журнал == всем попыткам", () -> {
            Bank bank = new Bank(15, THOUSAND);
            AtomicInteger ok = new AtomicInteger(), rejected = new AtomicInteger();
            check(runParallel(100, () -> {
                ThreadLocalRandom rnd = ThreadLocalRandom.current();
                for (int i = 0; i < 1000; i++) {
                    long from = rnd.nextInt(1, 16), to;
                    do { to = rnd.nextInt(1, 16); } while (to == from);
                    try { bank.transfer(from, to, bd(rnd.nextInt(1, 101))); ok.incrementAndGet(); }
                    catch (InsufficientFundsException e) { rejected.incrementAndGet(); }
                }
            }, 60), "таймаут");
            checkEq(bd(15000), bank.totalBalance(), "сумма");
            check(bank.noNegativeBalances(), "есть отрицательный баланс");
            check(ok.get() + rejected.get() == 100_000, "потеряны попытки");
            check(bank.getJournal().size() == ok.get() + rejected.get(), "журнал должен содержать все попытки");
            check(bank.getJournal().stream().filter(Transaction::success).count() == ok.get(), "число успешных записей");
            for (long id = 1; id <= 15; id++) {
                check(!bank.getAccount(id).getLock().isLocked(), "замок счёта " + id + " не освобождён");
            }
        });

        test("воспроизведение журнала: начальные балансы + журнал == итоговые балансы", () -> {
            Bank bank = new Bank(15, THOUSAND);
            check(runParallel(50, () -> {
                ThreadLocalRandom rnd = ThreadLocalRandom.current();
                for (int i = 0; i < 1000; i++) {
                    long from = rnd.nextInt(1, 16), to;
                    do { to = rnd.nextInt(1, 16); } while (to == from);
                    try { bank.transfer(from, to, bd(rnd.nextInt(1, 101))); }
                    catch (InsufficientFundsException ignored) { }
                }
            }, 60), "таймаут");
            Map<Long, BigDecimal> replay = new HashMap<>();
            for (long id = 1; id <= 15; id++) replay.put(id, THOUSAND);
            for (Transaction t : bank.getJournal()) {
                if (!t.success()) continue;
                replay.merge(t.from(), t.amount().negate(), BigDecimal::add);
                replay.merge(t.to(), t.amount(), BigDecimal::add);
            }
            for (long id = 1; id <= 15; id++) {
                checkEq(replay.get(id), bank.getAccount(id).getBalance(), "счёт " + id);
            }
        });

        test("согласованный снимок: totalBalance() во время переводов всегда == 15000", () -> {
            Bank bank = new Bank(15, THOUSAND);
            AtomicBoolean stop = new AtomicBoolean();
            AtomicBoolean violated = new AtomicBoolean();
            AtomicInteger snapshots = new AtomicInteger();
            Thread reader = new Thread(() -> {
                while (!stop.get()) {
                    if (bank.totalBalance().compareTo(bd(15000)) != 0) violated.set(true);
                    snapshots.incrementAndGet();
                }
            });
            reader.start();
            boolean done = runParallel(30, () -> {
                ThreadLocalRandom rnd = ThreadLocalRandom.current();
                for (int i = 0; i < 2000; i++) {
                    long from = rnd.nextInt(1, 16), to;
                    do { to = rnd.nextInt(1, 16); } while (to == from);
                    try { bank.transfer(from, to, bd(rnd.nextInt(1, 101))); }
                    catch (InsufficientFundsException ignored) { }
                }
            }, 60);
            stop.set(true);
            reader.join(10_000);
            check(done, "таймаут");
            check(snapshots.get() > 0, "читатель не сделал ни одного снимка");
            check(!violated.get(), "totalBalance() увидел несогласованную сумму");
        });
    }
}
