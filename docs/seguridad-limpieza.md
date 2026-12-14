# Seguridad y gestión de recursos

ADR-04 propone mínimo privilegio, identidades por servicio, cifrado en tránsito y reposo y gestión externa de secretos. ADR-10 propone OIDC/OAuth 2.0, PKCE para el cliente web, RBAC y MFA administrativo. Véase el [registro](adr/README.md).

Identidad implementa BCrypt, JWT propios y sesiones con refresh tokens. La federación requiere conservar identificadores internos y roles, migrar cuentas y verificar inicio de sesión con dos proveedores compatibles. Cognito y Keycloak son candidatos.

El entorno local tiene credenciales propias por base PostgreSQL y un usuario MongoDB de Telemetría. Conserva valores de desarrollo y credenciales compartidas del broker. El despliegue objetivo debe inyectar secretos, rotarlos y verificar roles de base de datos, colas y objetos por servicio. El token interno de expiración requiere configuración y una ruta funcional en Reservas.

Mantener inventario por entorno de contenedores, bases, colas, buckets, copias y recursos cloud. Documentar coste, propietario y procedimiento de retirada. Comprobar restauración antes de cerrar una prueba de recuperación.
