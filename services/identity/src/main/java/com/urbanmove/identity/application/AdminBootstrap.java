package com.urbanmove.identity.application;

import com.urbanmove.identity.tasks.IdentityTask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Crea el primer administrador al arrancar, a partir de IDENTITY_ADMIN_EMAIL e IDENTITY_ADMIN_PASSWORD.
 * Sin él nadie podría crear usuarios MAINTENANCE/ADMIN, porque el registro público siempre crea USER.
 * Las credenciales vienen del entorno: nunca se guardan en el repositorio.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {
    private static final Logger LOG = LoggerFactory.getLogger(AdminBootstrap.class);

    private final IdentityTask identityTask;
    private final String adminEmail;
    private final String adminPassword;

    public AdminBootstrap(IdentityTask identityTask,
                          @Value("${urbanmove.admin.email:}") String adminEmail,
                          @Value("${urbanmove.admin.password:}") String adminPassword) {
        this.identityTask = identityTask;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean hasEmail = !adminEmail.isBlank();
        boolean hasPassword = !adminPassword.isBlank();

        if (!hasEmail && !hasPassword) {
            LOG.info("Sin administrador inicial: IDENTITY_ADMIN_EMAIL e IDENTITY_ADMIN_PASSWORD no definidos");
            return;
        }
        if (hasEmail != hasPassword) {
            // Configuración a medias: mejor fallar al arrancar que quedarse sin admin sin darse cuenta.
            throw new IllegalStateException("Define IDENTITY_ADMIN_EMAIL e IDENTITY_ADMIN_PASSWORD a la vez");
        }

        if (identityTask.ensureAdmin(adminEmail, adminPassword)) {
            LOG.info("Administrador inicial creado");
        } else {
            LOG.info("Administrador inicial ya existente; no se modifica");
        }
    }
}
