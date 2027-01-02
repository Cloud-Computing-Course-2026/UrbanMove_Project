# Contrato del token de Identidad

[F10 service grants](f10/README.md) are issued by Identity. Consumer enforcement is pending.

**Versión 1.5.0.** Definido antes de implementar, como pide el [ADR-13](../../../../docs/adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md). Identidad emite estos tokens, y Usuarios e Historial los validan. La validación en Flota es F07 ([#29](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/29)). El trabajo se siguió en la [#56](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/56).

Identidad emite los tokens. Cada servicio los valida y decide qué permite. Son JWT firmados con HS256 y la clave `JWT_SECRET`.

## Contenido

| Claim | Token de persona | Token de servicio |
| --- | --- | --- |
| `iss` | Emisor del entorno, configurado con `JWT_ISSUER`: `urbanmove-local` o `urbanmove-aws` | Igual |
| `aud` | `["users", "history", "fleet", "reservations", "geolocation"]` | `["fleet"]` for Reservations and relocation_proposal, `["fleet", "geolocation"]` for Rentals, `["geolocation"]` for fleet, `["analytics"]` for relocation_demand, `["stations"]` for fleet_relocation |
| `sub` | UUID del usuario | Client ID from the grants table below |
| `subject_type` | `user` | `service` |
| `scope` | Permisos según el rol, separados por espacios | Permisos del servicio, separados por espacios |
| `email`, `role` | Presentes. `role` es `USER`, `MAINTENANCE` o `ADMIN` | Ausentes |
| `iat`, `exp` | Segundos Unix. `exp` = `iat` + 900 (15 minutos) | Igual. No hay refresh token |

- `aud` es siempre una lista, aunque tenga un solo valor. Usa los nombres de dominio del [ADR-01](../../../../docs/adr/ADR-01-microservicios-y-contenerizacion-portable.md): `users` cubre Identidad y Perfiles, que son un solo servicio.
- Cada servicio nuevo que reciba tokens de personas (Viajes, Monedero…) tendrá que añadirse a `aud` antes de validarlos. La lista está solo en [TokenAudience](../src/main/java/com/urbanmove/identity/model/TokenAudience.java), así que es un cambio pequeño y compatible. Los tokens emitidos antes del cambio no llevarán el valor nuevo hasta que se renueven.
- El orden de los permisos dentro de `scope` no significa nada.
- Un servicio debe ignorar los claims y permisos que no conozca. Añadirlos es un cambio compatible.

## Permisos

Los nombres son los de la [especificación de Flota](../../fleet/docs/especificacion.md#permisos-propuestos).

| Quién | `scope` |
| --- | --- |
| USER | `fleet.read geolocation.zones.read` |
| MAINTENANCE | `fleet.read fleet.maintenance geolocation.zones.read` |
| ADMIN | `fleet.read fleet.inventory fleet.audit fleet.purchase fleet.relocate geolocation.zones.read geolocation.zones.manage` |
| Reservas (`reservations`) | `fleet.assign fleet.release fleet.handoff` |
| Viajes (`rentals`) | `fleet.release fleet.start geolocation.parking.check` |
| Fleet (`fleet`) | `geolocation.membership.read` |
| `relocation_demand` | `analytics.relocation.read` |
| `relocation_proposal` | `fleet.relocation.propose` |
| `fleet_relocation` | `stations.relocation.manage` |

`fleet.assign` y `fleet.release` nunca se conceden a personas. Solo ADMIN recibe `fleet.purchase` para registrar y consultar compras. Only ADMIN receives `fleet.relocate` for F10.

La 1.4.0 añade el [catálogo de zonas](../../geolocation/README.md): cualquier persona lo consulta con `geolocation.zones.read` y solo ADMIN lo gestiona con `geolocation.zones.manage`. Es un cambio compatible. `geolocation.membership.read` sigue siendo solo de Flota: una persona recibe 403, aunque sea ADMIN.

La 1.5.0 permite a Viajes [comprobar si se puede aparcar](../../geolocation/README.md#comprobar-el-aparcamiento): su token añade `geolocation` en `aud` y el permiso `geolocation.parking.check`. Es un cambio compatible: Flota comprueba que `fleet` esté en la lista e ignora el permiso nuevo. Con ese token, Viajes recibe 403 en la consulta de vehículos de Flota y en la gestión de zonas.

## Validación

En cada petición, incluidas las repetidas:

1. **401** si falta el token o falla la firma (admitir solo HS256), `exp`, `iss`, `aud` (debe contener el nombre del propio servicio) o `subject_type`.
2. **403** si el token es válido pero `scope` no incluye el permiso de la operación.

Para saber si llama una persona o un servicio, usar `subject_type`, no el formato de `sub`.

### Activar la comprobación en un entorno desplegado

Los tokens emitidos antes de añadir estos claims no los llevan. Desplegar primero Identidad y esperar 15 minutos, para que caduquen, antes de desplegar el servicio que los exige. Quien aún tenga uno antiguo recibe 401 y obtiene otro con `/auth/refresh`, sin volver a iniciar sesión.

## Ejemplos

Contenido de los tokens ya decodificado. No se versionan tokens firmados.

Técnico de mantenimiento:

```json
{
  "iss": "urbanmove-local",
  "aud": ["users", "history", "fleet", "reservations", "geolocation"],
  "sub": "3f1c0c1e-8a52-4a57-9d0e-5b1f6c2d7e10",
  "subject_type": "user",
  "email": "tecnico@example.com",
  "role": "MAINTENANCE",
  "scope": "fleet.read fleet.maintenance geolocation.zones.read",
  "iat": 1798293600,
  "exp": 1798294500
}
```

Servicio de Reservas:

```json
{
  "iss": "urbanmove-local",
  "aud": ["fleet"],
  "sub": "reservations",
  "subject_type": "service",
  "scope": "fleet.assign fleet.release fleet.handoff",
  "iat": 1798293600,
  "exp": 1798294500
}
```

Casos que se deben rechazar, vistos desde un Flota local:

| Caso | Respuesta |
| --- | --- |
| `iss` = `urbanmove-aws`, o sin `iss` | 401 |
| `aud` = `["users", "history"]`, o sin `aud` | 401 |
| `exp` ya pasado, o firma hecha con otra clave | 401 |
| Sin `subject_type`, o con un valor distinto de `user` y `service` | 401 |
| Token de USER al asignar un vehículo (`fleet.assign`) | 403 |
| Token de Viajes al asignar un vehículo (`fleet.assign`) | 403 |

Un servicio puede probar su validación sin arrancar Identidad firmando tokens en sus tests con una clave exclusiva de pruebas.

## F12 service grant

**Identity 1.2.0 for #88.** The [token endpoint](../src/main/resources/static/openapi.yaml)
supports the Fleet grant. Geolocation enforces the grant. Fleet uses this grant for membership queries. The grant applies only to
[Fleet zone search](../../fleet/docs/zone-search/README.md).

Set `FLEET_CLIENT_SECRET` to enable the reserved client ID `fleet`. Use HTTP Basic with
`POST /auth/token` and form data `grant_type=client_credentials`.
Identity derives the audience and scope from the client registration.
Issue the following claims in addition to the existing issuer and time claims
(900 seconds, no refresh token, no personal claims).

```json
{
  "sub": "fleet",
  "subject_type": "service",
  "aud": ["geolocation"],
  "scope": "geolocation.membership.read"
}
```

Only Fleet receives this grant. Since 1.5.0 Rentals also targets Geolocation, but without
this permission, so it receives 403 here. Fleet checks the user's `fleet.read`
locally and never forwards that token. The grant permits only the
[membership query](../../geolocation/docs/zone-membership.yaml). It grants
no coordinate access, zone administration or position updates.

Geolocation applies the existing token checks with its own audience (401 for
invalid credentials). For a valid token require `subject_type=service`,
`sub=fleet` and the exact scope entry above (403 on authorization failure).
Fleet maps internal authentication and authorization failures to 503.


## Cómo obtiene su token un servicio

Reservations, Rentals and Fleet use OAuth 2.0 client credentials with separate secrets. Fleet has a fixed client ID.

```http
POST /auth/token
Authorization: Basic base64(id:secreto)
Content-Type: application/x-www-form-urlencoded

grant_type=client_credentials
```

```json
{
  "access_token": "<JWT>",
  "token_type": "Bearer",
  "expires_in": 900,
  "scope": "fleet.assign fleet.release fleet.handoff"
}
```

| Respuesta | Cuándo |
| --- | --- |
| 200 | Credenciales correctas. Lleva `Cache-Control: no-store` |
| 400 | Falta `grant_type` o no es `client_credentials` |
| 401 | Credenciales ausentes o incorrectas, con `WWW-Authenticate: Basic`. El mensaje no indica si falla el id o el secreto |

El servicio reutiliza el token hasta poco antes de que caduque y entonces pide otro. No necesita conocer `JWT_SECRET`.

Un token de servicio no vale como token de una persona: Usuarios, Historial y Reservas no están en su `aud`, su `subject_type` es `service` y no lleva `email` ni `role`.

## Límites conocidos

- Con HS256, quien puede verificar un token también puede firmarlo. `JWT_SECRET` solo debe llegar a los servicios que validan tokens y tiene que ser distinto en cada entorno. RS256 lo resolvería y queda como trabajo futuro.
- Un token no se puede revocar. Un cambio de rol tarda como máximo 15 minutos en notarse.
- El [ADR-10](../../../../docs/adr/ADR-10-autenticacion-y-autorizacion-federadas.md#fase-provisional) sitúa este contrato como fase provisional antes de Keycloak o Cognito.

## F11 service scopes

Identity issues fleet.handoff only to reservations and fleet.start only to rentals. Renew service tokens before switching to [Fleet v3](../../fleet/docs/f11/README.md). The fleet audience and service subjects are unchanged.
