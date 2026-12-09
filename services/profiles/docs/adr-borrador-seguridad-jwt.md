# ADR (borrador, sin número): validación del JWT en Perfiles y seguridad en el despliegue

> Sin número hasta que el grupo ordene la numeración de ADRs (`docs/adr/` tiene `ADR-001/002` y `0001-0007`).

## Contexto
Perfiles necesita saber qué usuario llama para aplicar la regla "propietario o ADMIN". El enunciado dice que
Perfiles "no debe emitir tokens ni controlar sesiones" (enunciado, p. 4): eso sigue siendo de Identidad.
Identidad emite access tokens JWT HS256 de 15 min con `sub` = userId, `email` y `role`.

## Decisión
1. **Cada servicio verifica el JWT en local** con el `JWT_SECRET` compartido (`JwtVerifier`): firma, caducidad,
   `sub` como UUID y rol conocido. Perfiles solo verifica; nunca firma.
2. **Sin API gateway.** No está en la teoría. En la práctica 10 se usa Amazon API Gateway delante de Lambdas,
   pero con `Authorization` en `NONE` (P10, p. 11): no valida tokens. Añadir un gateway que los valide sería una
   tecnología no vista y otro componente que operar.
3. **En un despliegue en AWS:**
   - **TLS en el balanceador.** El cifrado en tránsito es responsabilidad del cliente (IAM, p. 8 y p. 10, "TLS:
     datos en tránsito"). El punto natural para terminarlo es el Application Load Balancer de la P11 (P11, p. 2),
     que además comprueba la salud de cada instancia (en nuestros servicios, `/actuator/health`). Dentro de la
     VPC, los servicios hablan HTTP entre ellos.
   - **`JWT_SECRET` cifrado con KMS** (IAM, p. 10: "AWS KMS: claves de cifrado, creación, almacenamiento, uso y
     control de acceso") e inyectado como variable de entorno en el contenedor. En local está en el `.env`, que
     no se versiona (enunciado, p. 14).
   - **Roles de IAM, nunca claves de acceso** en el código ni en variables: la instancia o la tarea asume un rol
     con los permisos mínimos (IAM, p. 25-26; Computación, p. 44 "Rol de IAM para la instancia"). Las claves de
     acceso de programación (IAM, p. 17) solo se usan desde la CLI de un desarrollador.

## Alternativas descartadas
| Alternativa | Por qué no |
|---|---|
| Llamar a `GET /auth/verify` de Identidad en cada petición | Si Identidad cae, Perfiles deja de responder. Teorema CAP: "durante el corte, ¿esperar o responder?" (Bases de datos, p. 90-93). Verificando en local se elige responder, mientras los tokens no caduquen (15 min). Además suma latencia a cada petición. |
| API gateway que valide el token (p. ej. un authorizer) | No visto en el temario; P10 usa API Gateway sin autorización. Sería un único punto de entrada que operar y que puede fallar. |
| RS256 con clave pública publicada por Identidad | Evitaría compartir el secreto (los servicios solo tendrían la clave pública). Es la mejora natural, pero añade gestión de pares de claves no vista en clase. Queda como trabajo futuro. |

## Consecuencias
- (+) Perfiles escala horizontalmente sin estado de sesión: cualquier réplica verifica cualquier token
  (Bases de datos, p. 25; Tema 1, p. 8).
- (+) Un fallo de Identidad no tumba Perfiles.
- (−) El secreto se comparte entre servicios: si se filtra, se pueden fabricar tokens. Por eso solo llega por
  variable de entorno, nunca al repositorio, y en AWS se cifraría con KMS.
- (−) Un token robado vale hasta que caduca; por eso el access token dura solo 15 min (logout y rotación de
  refresh tokens en Identidad).
