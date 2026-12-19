package com.urbanmove.profiles.io;

import com.urbanmove.profiles.tasks.ports.UnitOfWork;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Adaptador de UnitOfWork con una transacción de base de datos de Spring (TransactionTemplate). */
@Component("profilesUnitOfWork") // nombre propio: Identidad tiene una clase con el mismo nombre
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
