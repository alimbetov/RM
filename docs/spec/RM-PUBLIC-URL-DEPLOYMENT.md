# RM-URL-STANDARD-R1 — единый стандарт публичных URL и deployment

**Статус:** обязательный нормативный стандарт для всех последующих разработок RM, GAZ, FAS, backend, frontend и интеграций. Утверждение владельцем 2026-12-08. Дополнение к RM-PLATFORM-STANDARD-R2. Исходный implementation candidate: d8afac5074db257b7bd6b553dcaa9389cec897c1. Принятие стандарта не означает завершённую runtime-квалификацию, GREEN CI или production admission.

## 1. Единственный источник публичного адреса

Конфигурация `rm.url`, через RmUrlProperties и PublicUrlResolver:

```dotenv
RM_HOSTNAME=rm.example.kz
RM_URL_SCHEME=https
RM_URL_PORT=443
RM_CONTEXT_PATH=
RM_URL_STRICT_DEPLOYMENT=true
```

Пример условного production-домена, не реальные deployment credentials. Стандартные HTTP/HTTPS порты исключаются из адреса. Origin = scheme + host + optional port; public base = origin + external context prefix; API base = public base + /api/v1. Не удваивать prefix и /api/v1. Strict deployment/prod/production требует HTTPS и DNS hostname, исключает localhost и конфликтующий native origin. Hostname нормализуется к lowercase при binding и при offline OpenAPI rendering. Legacy native origin допускается только как проверка равенства canonical origin во всех профилях с Native HTTP; он никогда не выбирает альтернативный origin. Native HTTP требует canonical HTTPS, независимо от strict deployment. Не выводить публичный адрес из Host, Forwarded или X-Forwarded-*.

## 2. Обязательные компоненты и границы

| Компонент | Ответственность |
|---|---|
| RmUrlProperties | Валидация настроек |
| PublicUrlResolver | Origin, base, URI expansion, encoding |
| ApiRoutes | Общие шаблоны контроллеров, security и typed resolvers |
| ApiOperationUrlResolver | Разрешение зарегистрированной пары HTTP method/path; не авторизация |
| FileUrlResolver | Файловые операции и storage-independent ссылки |
| BusinessUrlResolver | Бизнес-ссылки, QR, уведомления, задачи |
| CanonicalLinkAdvice | Ссылки в допущенных HTTP-ответах без случайного изменения DTO |
| UrlDeploymentGuard | Fail-fast deployment policy |
| CrmCommunicationUrlService | Внутренний выпуск scoped capability links, без логирования токенов |

Новые собственные абсолютные URL создаются только через эти компоненты. Не добавлять параллельный URL builder в доменах, DTO, мапперах, контроллерах, шаблонах уведомлений или frontend. Новый тип ссылки расширяет существующий resolver. Относительные MVC mappings и security patterns сохраняют семантику; общие маршруты используют ApiRoutes. Любой новый HTTP endpoint включается в применимые inventory, OpenAPI, security allowlist и проверку method/path. Отдельные внешние IdP, JWKS, SMTP, RustFS/S3, БД, FX provider и тестовые fixture endpoints не являются публичным RM origin; использовать их собственную конфигурацию. Не переписывать внешние ссылки механически.

Path variables и query values проверяются и кодируются централизованно; не принимать произвольные внешние URL, traversal, CRLF, неконтролируемые redirects. Повторяющиеся query values сохраняются. Стандарт не отменяет профильные ограничения и validation бизнес-параметров. Если тип маршрута пока не поддерживается, расширить resolver и тесты в том же пакете, не обходить стандарт.

## 3. Files, media, reports, QR и communications

Сохранять идентификаторы, метаданные, storage provider и внутренние object keys; не использовать абсолютный deployment-dependent URL как постоянную бизнес-идентичность в БД, outbox или событии. Генерировать ссылки при выдаче/доставке. Исторические неизменяемые evidence и явно разрешённые внешние URL имеют собственную семантику.

Все upload/download/preview/gallery/avatar/media/report операции используют существующие допущенные маршруты и нужный transport (Native или OIDC binary), с явным media scope там, где требуется. LOCAL и RustFS не меняют публичный контракт. Не раскрывать bucket, object key, внутренний endpoint, оригиналы и секреты. Любая ссылка — навигация, а не право доступа; каждый target повторно проверяет tenant, actor, RBAC, object/lifecycle state и revocation. Не генерировать ссылки на недоступные или отозванные ресурсы без явно предусмотренной контрактом семантики.

QR и notification targets хранят typed identity; URL строится при выдаче. CRM capability links выпускаются только через существующий consent service и gate, по HTTPS; не логировать, не помещать в общие Link headers или диагностику, не расширять права и не включать delivery автоматически.

## 4. Frontend, OpenAPI и reverse proxy

Same-origin frontend использует относительные маршруты с известным внешним prefix; runtime discovery через существующий GET /api/v1/health и X-RM-Public-Base, X-RM-Api-Base. Не хардкодить домен в JS/TS, build artifacts или API clients. Не передавать cookies/credentials произвольному origin. Link headers — навигационные подсказки; DTO и OpenAPI меняются только через согласованный контракт. Для внешнего /rm настроить ingress на удаление prefix перед передачей unchanged MVC route. Secure host-only cookies и CSRF обязательны; после смены hostname браузеру нужна новая сессия.

OpenAPI хранит origin-neutral reviewed contracts. Deployment overlay использует public base, не API base, так как paths уже содержат /api/v1:
```bash
python3 scripts/qualification/render_rm_openapi.py --output /tmp/rm-openapi-deployment
python3 -m unittest discover -s scripts/qualification -p test_render_rm_openapi.py
```
Output — новая директория вне reviewed sources. Скрипт меняет только top-level servers в копиях, отклоняет path/operation overrides. Это offline tool, не runtime Swagger endpoint. Проверять parity со Spring runtime (включая property precedence) и ingress.

## 5. Обязательный стандарт тестов и CI

Для каждого нового или изменённого API/URL producer:
- Согласовать controller method/path, security matcher, frozen route inventory, reviewed OpenAPI, DTO и counters; сохранить positive и negative admission checks.
- Проверить URL через production resolver и реальную Spring configuration. Для HTTP integration tests абсолютный RM URL и допустимый Origin строить через resolver; относительные MockMvc routes разрешены для проверки MVC/security contracts, при наличии общей route parity qualification. Отрицательные hostile-origin/Host fixtures намеренно отличаются. Не подменять независимые expected route assertions вычислением из проверяемого кода.
- Проверить как минимум два hostname, default/nondefault port, external prefix, encoding и отсутствие leakage. Для файлов/бизнес-ссылок проверять фактические response headers/DTO и переход к target с допустимым и запрещённым actor. Проверять реальные PostgreSQL/storage и reverse-proxy сценарии там, где применимо; unit test не заменяет E2E.
- Проверить все условно активируемые API-профили и registered operation coverage; отсутствие mapping в одном context не считается покрытием другого.
- Запустить применимые URL suites и существующие domain/HTTP tests. Новые тесты зарегистрировать в существующих CI selections, не исключая старые. При изменении workflows соблюдать reviewedBlob synchronization из README.
- Проверить `scripts/qualification/audit_rm_public_urls.py` и классифицировать findings. REJECT — исправить; REVIEW — документировать назначение. Не вводить blanket allowlist. Включить блокирующий --enforce после проверки фактического baseline. Regex scan не является AST-complete proof.

## 6. Development Definition of Done / FAS

В каждом пакете, затрагивающем API, файл, ссылку, конфигурацию, frontend или HTTP-тесты, записывать: затронутые операции/producer, использованный resolver, security/contract parity, тесты и их результаты, exceptions и незакрытые findings, exact SHA. Если аспект неприменим, кратко обосновать N/A. При подтверждённом нарушении исправлять в том же пакете или фиксировать открытый P0 blocker; не выдавать candidate за AUDITED.

Разработка в base_dev пакетами может продолжаться до завершения CI по разрешению владельца; это не отменяет обязательные проверки, не переносит старое evidence на новый SHA автоматически и не даёт release admission. FAS закрывается пооперационно в RM-FAS-AUDIT-REGISTER только после фактических доказательств и проверки применимости. Exact-SHA acceptance и production gates сохраняются. Не расширять MVP, не включать feature flags и не выполнять deployment по факту принятия стандарта.

## 7. Текущий implementation status

Ядро resolver, часть typed routes, security reconciliation, HTTP links, deployment overlay и URL tests реализованы как candidate. Full profile inventory, аудит всех HTTP clients/producers, blocking architecture enforcement, ingress migration E2E, per-operation FAS и Exact-SHA acceptance остаются незакрытыми до подтверждения. Frontend исходники не обнаружены в проверенном дереве backend. Ссылки на текущие пакеты: [ALL-API](../reviews/RM-GAZ-URL-FINAL-ALL-API.md), [TRANSPORTS](../reviews/RM-GAZ-URL-FINAL-TRANSPORTS.md), [E-Q](../reviews/RM-GAZ-URL-PACK-E-Q.md).
