package com.urbanmove.history.infrastructure;

import com.urbanmove.history.application.UnitOfWork;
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
}
