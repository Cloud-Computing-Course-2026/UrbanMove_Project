# Seguridad y gestión de recursos

ADR-04 propone mínimo privilegio, identidades por servicio, cifrado en tránsito y reposo y gestión externa de secretos. ADR-10 propone OIDC/OAuth 2.0, PKCE para el cliente web, RBAC y MFA administrativo. Véase el [registro](adr/README.md).

Identidad implementa BCrypt, JWT propios y sesiones con refresh tokens. El [contrato del token](../applications/services/users/docs/contrato-token.md) fija emisor, audiencia, tipo y permisos. Usuarios e Historial ya los comprueban, y Reservas y Viajes pueden pedir su propio token. La federación requiere conservar identificadores internos y roles, migrar cuentas y verificar inicio de sesión con dos proveedores compatibles. Cognito y Keycloak son candidatos.

Para [Flota](../applications/services/fleet/docs/especificacion.md#permisos-propuestos) y posteriormente [Estaciones](../applications/services/stations/README.md#piloto-propuesto) se propone vincular emisor y sujeto con la identidad interna. Cada servicio comprobará firma, emisor, caducidad, tipo de token y audiencia o cliente según el perfil del emisor. Traducirá los permisos externos a permisos propios antes de autorizar cada operación. Probar también el rechazo de tokens del otro entorno.

El entorno local tiene credenciales propias por base PostgreSQL y un usuario MongoDB de Telemetría. Conserva valores de desarrollo y credenciales compartidas del broker. El despliegue objetivo debe inyectar secretos, rotarlos y verificar roles de base de datos, colas y objetos por servicio. Reservas exige el token interno de expiración para arrancar y lo compara en tiempo constante. Falta inyectarlo en la función al desplegarla.

Mantener inventario por entorno de contenedores, bases, colas, buckets, copias y recursos cloud. Documentar coste, propietario y procedimiento de retirada. Comprobar restauración antes de cerrar una prueba de recuperación.
