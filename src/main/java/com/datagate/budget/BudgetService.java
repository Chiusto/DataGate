package com.datagate.budget;

import com.datagate.config.DataGateProperties;
import com.datagate.store.BudgetRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;

@Service
public class BudgetService {

    private final BudgetRepository repository;
    private final DataGateProperties properties;
    private final TransactionTemplate transactionTemplate;

    public BudgetService(BudgetRepository repository, DataGateProperties properties,
                         TransactionTemplate transactionTemplate) {
        this.repository = repository;
        this.properties = properties;
        this.transactionTemplate = transactionTemplate;
    }

    public void ensureAccount(String accountKey) {
        repository.ensureAccount(accountKey, properties.defaultBudget());
    }

    public boolean reserve(String accountKey, long amount) {
        ensureAccount(accountKey);
        return repository.reserve(accountKey, amount);
    }

    public boolean settle(String accountKey, long reservedAmount, long actualAmount, String taskId, Instant now) {
        Boolean result = transactionTemplate.execute(status ->
                repository.settle(accountKey, reservedAmount, actualAmount, taskId, now));
        return Boolean.TRUE.equals(result);
    }

    public boolean refund(String accountKey, long reservedAmount, String taskId, Instant now) {
        Boolean result = transactionTemplate.execute(status ->
                repository.refund(accountKey, reservedAmount, taskId, now));
        return Boolean.TRUE.equals(result);
    }

    public boolean charge(String accountKey, long amount, String taskId, Instant now) {
        Boolean result = transactionTemplate.execute(status ->
                repository.charge(accountKey, amount, taskId, now));
        return Boolean.TRUE.equals(result);
    }

    public long balance(String accountKey) {
        return repository.balance(accountKey);
    }

    public void resetAccount(String accountKey, long balance) {
        repository.resetAccount(accountKey, balance);
    }
}
