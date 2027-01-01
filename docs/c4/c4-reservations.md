# Contenedores del dominio de Reservas

La vista aplica ADR-14, ADR-17 y ADR-19. ADR-03 y ADR-08 siguen propuestos en el [registro](../adr/README.md). La API, la persistencia, la coordinación con Flota, la operación de caducidad y la publicación de eventos están implementadas. Sigue pendiente el planificador que active la caducidad.

~~~mermaid
C4Container
    title Reservas - arquitectura objetivo propuesta
    Person(user, "Usuario", "Solicita reservas")
    System_Ext(scheduler, "Planificador sustituible", "Activa expiraciones")
    Container_Boundary(system, "UrbanMove") {
        Container(api, "Reservas", "Java / REST", "Casos de uso y puertos")
        ContainerDb(db, "Datos de Reservas", "Persistencia propia", "Reservas y outbox")
        ContainerQueue(bus, "Bus de eventos", "RabbitMQ / exchange urbanmove.events", "Entrega por contrato")
        Container(history, "Historial", "Java / consumidor", "Actividad de cada usuario")
        Container(ingest, "Ingesta", "Python / adaptador de objetos", "Valida y almacena eventos")
        ContainerDb(lake, "Data Lake", "Almacenamiento de objetos", "raw / trusted / curated")
    }
    Rel(user, api, "Solicita y consulta", "REST")
    Rel(scheduler, api, "Solicita expiración idempotente", "Contrato interno")
    Rel(api, db, "Transacción local", "Puerto de persistencia")
    Rel(api, bus, "Publica desde la outbox y espera confirmación", "CloudEvents / AMQP")
    Rel(bus, history, "Cola propia", "CloudEvents / AMQP")
    Rel(bus, ingest, "Cola propia", "CloudEvents / AMQP")
    Rel(ingest, lake, "Escribe objetos", "Puerto de almacenamiento")
~~~

La coordinación con Flota, Viajes y Monedero requiere acordar contratos y compensaciones. El bloqueo en una base local protege sus propias invariantes. Las garantías distribuidas se verifican en la [guía de pruebas](../pruebas-y-demostracion.md).
