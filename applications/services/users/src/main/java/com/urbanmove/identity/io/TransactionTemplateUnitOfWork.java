package com.urbanmove.identity.io;

import com.urbanmove.identity.tasks.ports.UnitOfWork;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Adaptador de UnitOfWork con una transacción de base de datos de Spring (TransactionTemplate). */
@Component
public class TransactionTemplateUnitOfWork implements UnitOfWork {
    private final TransactionTemplate transactions;

    public TransactionTemplateUnitOfWork(TransactionTemplate transactions) {
        this.transactions = transactions;
    }

    @Override
    public <T> T call(Supplier<T> work) {
        return transactions.execute(status -> work.get());
    }

    @Override
    public void run(Runnable work) {
        transactions.executeWithoutResult(status -> work.run());
    }
}
