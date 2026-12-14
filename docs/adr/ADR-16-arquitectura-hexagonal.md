# ADR-16 — Arquitectura hexagonal

| Campo | Valor |
|---|---|
| **Estado** | Reformulación propuesta; pendiente de ratificación |
| **Área** | Desarrollo y arquitectura software |
| **Patrones** | Ports & Adapters, Dependency Inversion |
| **Relacionados** | ADR-01, ADR-17, ADR-19 |

### Contexto

La lógica de negocio no debe depender de frameworks, bases de datos, servicios cloud ni protocolos de infraestructura.

### Decisión

Implementar microservicios mediante arquitectura hexagonal en Java y Spring Boot, aislando el dominio de los frameworks y del proveedor cloud. Las interfaces se definen en la aplicación y se implementan en infraestructura; las dependencias de código apuntan hacia el interior.

```text
microservice/
├── domain/
│   ├── model/
│   ├── service/
│   └── event/
├── application/
│   ├── usecase/
│   └── port/
│       ├── in/
│       └── out/
├── infrastructure/
│   ├── adapter/
│   │   ├── in/
│   │   └── out/
│   └── configuration/
└── bootstrap/
```

Ejemplo de puerto:

```java
public interface EventPublisher {
    void publish(DomainEvent event);
}
```

Implementaciones posibles: `EventBridgePublisher`, `KafkaEventPublisher`, `RabbitMQEventPublisher` e `InMemoryEventPublisher`. La selección se realizará mediante configuración e inyección de dependencias.

### Justificación

Aplica inversión de dependencias (DIP), mejora la testabilidad y permite sustituir tecnología sin tocar las reglas de negocio.

### Alternativas consideradas

Acceso directo a SDK cloud desde casos de uso y arquitectura en capas con dependencia directa de infraestructura.

### Consecuencias

Más interfaces y adaptadores, a cambio de mejor portabilidad y aislamiento.

### Criterio de aceptación

Verificar con ArchUnit que dominio y aplicación no importan clases de infraestructura ni SDK cloud.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
