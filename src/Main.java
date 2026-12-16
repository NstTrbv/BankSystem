import java.math.BigDecimal;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class Main {
    private static final int THREADS = 100;
    private static final int TRANSFERS_PER_THREAD = 1000;

    public static void main(String[] args) {
        Bank bank = new Bank();

        try (Scanner scanner = new Scanner(System.in)) {
            boolean running = true;

            while (running) {
                printMenu();
                System.out.print("Выберите действие: ");
                String choice = scanner.nextLine().trim();

                try {
                    switch (choice) {
                        case "1" -> createAccount(scanner, bank);
                        case "2" -> showAccounts(bank);
                        case "3" -> deposit(scanner, bank);
                        case "4" -> withdraw(scanner, bank);
                        case "5" -> transfer(scanner, bank);
                        case "6" -> showJournal(bank);
                        case "7" -> runRandomTransfers(bank);
                        case "8" -> System.out.println(
                                "Общая сумма денег: " + bank.totalBalance());
                        case "0" -> running = false;
                        default -> System.out.println("Нет такого пункта меню.");
                    }
                } catch (InsufficientFundsException | IllegalArgumentException e) {
                    System.out.println("Операция не выполнена: " + e.getMessage());
                } catch (Exception e) {
                    System.out.println("Ошибка: " + e.getMessage());
                }

                System.out.println();
            }
        }

        System.out.println("Работа банковской системы завершена.");
    }

    private static void printMenu() {
        System.out.println("БАНКОВСКАЯ СИСТЕМА");
        System.out.println("1. Создать счёт");
        System.out.println("2. Показать все счета");
        System.out.println("3. Пополнить счёт");
        System.out.println("4. Снять деньги");
        System.out.println("5. Перевести деньги");
        System.out.println("6. Показать журнал транзакций");
        System.out.println("7. Запустить массовые случайные переводы");
        System.out.println("8. Показать общую сумму денег");
        System.out.println("0. Выход");
        System.out.println("----------------------------------");
    }

    private static void createAccount(Scanner scanner, Bank bank) {
        BigDecimal balance = readAmount(scanner, "Введите начальный баланс: ");
        Account account = bank.createAccount(balance);

        System.out.println("Создан счёт №" + account.getId()
                + " с балансом " + account.getBalance());
    }

    private static void showAccounts(Bank bank) {
        List<Account> accounts = bank.getAccounts();

        if (accounts.isEmpty()) {
            System.out.println("Счетов пока нет.");
            return;
        }

        System.out.println("Список счетов:");

        for (Account account : accounts) {
            System.out.println("Счёт №" + account.getId()
                    + " | Баланс: " + account.getBalance());
        }
    }

    private static void deposit(Scanner scanner, Bank bank) {
        long id = readLong(scanner, "Номер счёта: ");
        BigDecimal amount = readAmount(scanner, "Сумма пополнения: ");

        bank.deposit(id, amount);
        System.out.println("Счёт успешно пополнен.");
    }

    private static void withdraw(Scanner scanner, Bank bank)
            throws InsufficientFundsException {
        long id = readLong(scanner, "Номер счёта: ");
        BigDecimal amount = readAmount(scanner, "Сумма снятия: ");

        bank.withdraw(id, amount);
        System.out.println("Деньги успешно сняты.");
    }

    private static void transfer(Scanner scanner, Bank bank)
            throws InsufficientFundsException {
        long from = readLong(scanner, "Счёт отправителя: ");
        long to = readLong(scanner, "Счёт получателя: ");
        BigDecimal amount = readAmount(scanner, "Сумма перевода: ");

        bank.transfer(from, to, amount);
        System.out.println("Перевод успешно выполнен.");
    }

    private static void showJournal(Bank bank) {
        var journal = bank.getJournal();

        if (journal.isEmpty()) {
            System.out.println("Журнал транзакций пуст.");
            return;
        }

        System.out.println("Журнал транзакций:");

        for (Transaction transaction : journal) {
            System.out.println(transaction);
        }
    }

    private static void runRandomTransfers(Bank bank)
            throws InterruptedException {
        int accountCount = bank.accountCount();

        if (accountCount < 2) {
            System.out.println(
                    "Для случайных переводов необходимо создать минимум два счёта.");
            return;
        }

        BigDecimal before = bank.totalBalance();

        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);

        long start = System.nanoTime();

        for (int t = 0; t < THREADS; t++) {
            pool.submit(() -> {
                ThreadLocalRandom random = ThreadLocalRandom.current();

                for (int i = 0; i < TRANSFERS_PER_THREAD; i++) {
                    long from = random.nextInt(1, accountCount + 1);
                    long to;

                    do {
                        to = random.nextInt(1, accountCount + 1);
                    } while (to == from);

                    BigDecimal amount =
                            BigDecimal.valueOf(random.nextInt(1, 101));

                    try {
                        bank.transfer(from, to, amount);
                        succeeded.incrementAndGet();
                    } catch (InsufficientFundsException e) {
                        rejected.incrementAndGet();
                    }
                }
            });
        }

        pool.shutdown();

        if (!pool.awaitTermination(60, TimeUnit.SECONDS)) {
            pool.shutdownNow();
            System.out.println("Время ожидания истекло.");
            return;
        }

        long elapsed = TimeUnit.NANOSECONDS.toMillis(
                System.nanoTime() - start);

        BigDecimal after = bank.totalBalance();

        System.out.println("Массовые переводы завершены.");
        System.out.println("Всего попыток: "
                + (succeeded.get() + rejected.get()));
        System.out.println("Успешных переводов: " + succeeded.get());
        System.out.println("Отказов из-за нехватки средств: " + rejected.get());
        System.out.println("Общая сумма до: " + before);
        System.out.println("Общая сумма после: " + after);
        System.out.println("Деньги сохранены: "
                + (before.compareTo(after) == 0));
        System.out.println("Отрицательных балансов нет: "
                + bank.noNegativeBalances());
        System.out.println("Записей в журнале: " + bank.getJournal().size());
        System.out.println("Время выполнения: " + elapsed + " мс");
    }

    private static long readLong(Scanner scanner, String prompt) {
        System.out.print(prompt);
        return Long.parseLong(scanner.nextLine().trim());
    }

    private static BigDecimal readAmount(Scanner scanner, String prompt) {
        System.out.print(prompt);

        BigDecimal amount = new BigDecimal(
                scanner.nextLine().trim().replace(',', '.'));

        return amount;
    }
}
