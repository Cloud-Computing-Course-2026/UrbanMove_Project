package com.urbanmove.reservations.infrastructure.persistence;

import com.urbanmove.reservations.application.UnitOfWork;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Adaptador de UnitOfWork con una transacción de Spring. */
@Component
class TransactionTemplateUnitOfWork implements UnitOfWork {
    private final TransactionTemplate transactions;

    TransactionTemplateUnitOfWork(TransactionTemplate transactions) {
        this.transactions = transactions;
    }

    @Override
    public <T> T call(Supplier<T> work) {
        return transactions.execute(status -> work.get());
    }
}
