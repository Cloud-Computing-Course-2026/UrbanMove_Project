# ADR-10 — Autenticación y autorización federadas

| Campo | Valor |
|---|---|
| **Estado** | Reformulación propuesta; pendiente de ratificación |
| **Área** | Seguridad |
| **Estándares** | OAuth 2.0, OpenID Connect, JWT |
| **Modelo** | RBAC |
| **Relacionados** | ADR-04, ADR-16, ADR-19 |

### Contexto

UrbanMove debe autenticar usuarios, administradores y personal de mantenimiento sin desarrollar su propia plataforma de identidades.

### Decisión

Delegar autenticación en un proveedor compatible con OpenID Connect y usar OAuth 2.0 para autorización. Para la PWA se preferirá Authorization Code con PKCE. Los servicios validarán tokens y aplicarán sus reglas de autorización. Se exigirá MFA para administradores.

Los identificadores internos de usuario no dependerán directamente del identificador propietario de un proveedor.

| Proveedor | Uso |
|---|---|
| Amazon Cognito | Primera opción en AWS |
| Keycloak | Alternativa local y portable |
| Microsoft Entra ID | Alternativa |
| Auth0 | Alternativa |

### Fase provisional

Este ADR sigue propuesto. Mientras no se adopte un proveedor, Identidad emite JWT propios firmados con HS256, según el [contrato del token](../../applications/services/users/docs/contrato-token.md). La ampliación con emisor, audiencia y permisos está pendiente de implementar. Los servicios obtendrán el suyo con *client credentials* de OAuth 2.0, un flujo que también ofrecen Keycloak y Cognito, para facilitar el cambio posterior.

Quedan para después Keycloak y Cognito, RS256 con clave pública y MFA para administradores. Con HS256, cada servicio que verifica tokens conoce la clave con la que se firman.

### Justificación

Permite cambiar de proveedor de identidad manteniendo perfiles, roles y datos de negocio.

### Alternativas consideradas

Autenticación propia basada en contraseñas y dependencias directas de Cognito en el dominio.

### Consecuencias

Migrar identidades puede exigir trasladar cuentas, reasociar identificadores y restablecer credenciales o factores MFA.

### Criterio de aceptación

Autenticar mediante Cognito y Keycloak sin alterar los mismos casos de uso de la aplicación.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
