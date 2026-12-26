# Nota técnica de seguridad de Perfiles en Usuarios


## Contexto
Perfiles necesita saber qué usuario llama para aplicar la regla "propietario o ADMIN". El enunciado dice que
Perfiles "no debe emitir tokens ni controlar sesiones" (enunciado, p. 4): eso sigue siendo de Identidad.
Identidad emite access tokens JWT HS256 de 15 min, con los claims del [contrato del token](contrato-token.md).

## Implementación del componente
1. **Cada servicio verifica el JWT en local** con el `JWT_SECRET` compartido (`JwtVerifier`): firma (solo HS256), caducidad,
   emisor (`iss`), que `aud` incluya `users`, que sea de una persona (`subject_type`),
   `sub` como UUID y rol conocido. Perfiles solo verifica; nunca firma.
2. **En local no hay API Gateway; en AWS iría delante, pero sin sustituir esta verificación.** En clase hemos visto
   REST APIs delante de Lambdas (P10, p. 11, con `Authorization` en `NONE`) y APIs HTTP como proxy
   delante de un backend, con integraciones de proxy HTTP que dirigen una ruta a un recurso HTTP
   (AWS Academy Cloud Developing, módulo 6). En AWS pondríamos una API HTTP con integración proxy HTTP hacia
   los servicios: un único punto de entrada que solo enruta. Cada servicio seguiría comprobando el token, porque:
   - el autorizador JWT de las APIs HTTP solo admite algoritmos RSA y nuestros tokens van firmados con HS256
     ([documentación de AWS](https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-jwt-authorizer.html),
     no es del temario);
   - la regla "propietario o ADMIN" compara el usuario del token con el perfil pedido: es lógica de Perfiles;
   - si alguien llega al servicio sin pasar por el gateway, también se le exige un token válido.
3. **En un despliegue en AWS:**
   - **TLS en el balanceador.** El cifrado en tránsito es responsabilidad del cliente (IAM, p. 8 y p. 10, "TLS:
     datos en tránsito"; AWS Academy Cloud Foundations, módulo 4). El punto natural para terminarlo es el Application Load Balancer de la P11 (P11, p. 2),
     que además comprueba la salud de cada instancia (en nuestros servicios, `/actuator/health`) y deja de enviarle
     tráfico si falla (AWS Academy Cloud Foundations, módulo 10). Dentro de la
     VPC, los servicios hablan HTTP entre ellos.
   - **`JWT_SECRET` cifrado con KMS** (IAM, p. 10: "AWS KMS: claves de cifrado, creación, almacenamiento, uso y
     control de acceso") e inyectado como variable de entorno en el contenedor. En local está en el `.env`, que
     no se versiona (enunciado, p. 14).
   - **Roles de IAM, nunca claves de acceso** en el código ni en variables: la instancia o la tarea asume un rol
     con los permisos mínimos (IAM, p. 25-26; Computación, p. 44 "Rol de IAM para la instancia"). Es lo que hace la
     P12 (p. 10-11): la EC2 usa su perfil de instancia para autenticarse en ECR. Las claves de acceso de programación
     (IAM, p. 17) quedan fuera de los servicios: la CLI de un desarrollador y el pipeline de despliegue, que en la P12
     (p. 7) usa credenciales temporales de sesión guardadas en GitHub Secrets, nunca en el repositorio.
   - **AWS WAF** protege contra inyección SQL y XSS (AWS Academy Cloud Developing, módulo 6). Se asocia a una REST API, no a una
     API HTTP ([comparativa de AWS](https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-vs-rest.html)):
     si lo quisiéramos, habría que elegir REST API, como en la P10, o ponerlo en el balanceador. En el servicio, las
     consultas van parametrizadas (`JdbcTemplate`), que ya evita la inyección SQL.

## Alternativas descartadas
| Alternativa | Por qué no |
|---|---|
| Llamar a `GET /auth/verify` de Identidad en cada petición | Si Identidad cae, Perfiles deja de responder. Teorema CAP: "durante el corte, ¿esperar o responder?" (Bases de datos, p. 90-93). Verificando en local se elige responder, mientras los tokens no caduquen (15 min). Además suma latencia a cada petición. |
| Que API Gateway valide el token y los servicios se fíen | No admite nuestros tokens HS256 sin pasar antes a RSA, y dejaría desprotegido al servicio si se le llama sin pasar por el gateway. Además, en local (compose) no hay gateway. |
| RS256 con clave pública publicada por Identidad | Evitaría compartir el secreto (los servicios solo tendrían la clave pública). Es la mejora natural, pero añade gestión de pares de claves no vista en clase. Permitiría también usar el autorizador JWT de API Gateway. Queda como trabajo futuro. |

## Consecuencias
- (+) Perfiles escala horizontalmente sin estado de sesión: cualquier réplica verifica cualquier token
  (Bases de datos, p. 25; Tema 1, p. 8).
- (+) Un fallo de Identidad no tumba Perfiles.
- (−) El secreto se comparte entre servicios: si se filtra, se pueden fabricar tokens. Por eso solo llega por
  variable de entorno, nunca al repositorio, y en AWS se cifraría con KMS.
- (+) Un token de otro entorno, de otro servicio o emitido para Reservas o Viajes se rechaza con 401.
- (−) Un token robado vale hasta que caduca; por eso el access token dura solo 15 min (logout y rotación de
  refresh tokens en Identidad).


La fuente de decisiones es el registro com?n en docs/adr. Esta nota describe la implementaci?n de seguridad de Perfiles integrada en Usuarios.

Consultar [ADR-04](../../../../docs/adr/ADR-04-minimo-privilegio-y-proteccion-de-datos.md), [ADR-10](../../../../docs/adr/ADR-10-autenticacion-y-autorizacion-federadas.md) y [ADR-19](../../../../docs/adr/ADR-19-independencia-del-proveedor-cloud.md) para las decisiones comunes.
