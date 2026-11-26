# Fixed Deposit Service — Safe Retries

A Spring Boot service that opens fixed deposits (FDs) through a bank API **safely**:

- **No duplicate FDs on retries:** the same request always maps to the same bank `transactionRef`, and we always ask the bank first.
- **No lost results on timeouts:** a timeout returns `202 PENDING`, and the bank's status API tells us later what really happened.
- **No customer data in logs:** one log line per request, with no bodies and never the full account number.

The service stores **nothing**. The bank's records are the only source of truth.

---

## Tech stack

| | |
|---|---|
| Language | Java 21 (also tested on JDK 25) |
| Framework | Spring Boot 4.2 (Spring MVC, `RestClient`, Validation, Actuator) |
| Resilience | Resilience4j 2.3 core: `CircuitBreaker`, `Retry`. There is no Boot 4 starter yet, so both are wired in code |
| Build / tests | Maven (wrapper included), JUnit, Mockito, MockMvc, `MockRestServiceServer` |

---

## How to run

**You need** JDK 21 or newer. Maven is not needed, because the wrapper (`./mvnw`) is included.

```bash
# Start the app on http://localhost:8080
./mvnw spring-boot:run

# If port 8080 is busy, use another port (the fake bank URL follows it automatically)
./mvnw spring-boot:run -Dspring-boot.run.arguments=--server.port=8099

# Run all tests
./mvnw test
```

The fake bank runs **inside the same app**, under `/fake-bank`. Our service calls it over HTTP like a real external system, using `bank.base-url` (by default `http://localhost:${server.port}/fake-bank`). It is never called as a Java method.

---

## API

| Method & path | Purpose |
|---|---|
| `POST /v1/deposits` | Open an FD. Headers `Idempotency-Key` and `X-Client-Id` are required |
| `GET /v1/deposits/{transactionRef}` | Status of a deposit, asked from the bank |
| `GET /actuator/bankcircuitbreaker` | Circuit breaker state (bonus 2) |
| `POST /fake-bank/fd`, `GET /fake-bank/transactions/{ref}` | The fake bank (test double of the external bank) |

**Response shape for every outcome** (`status` is `SUCCESS`, `FAILED` or `PENDING`):

```json
{"transactionRef":"FDaf83265748eb3bcaa5","status":"SUCCESS","fdAccountNumber":"FD9000001001","reasonCode":null,"maskedSourceAccount":"XXXXXXXX7890"}
```

**One error shape for every error:**

```json
{"reasonCode":"BANK_UNAVAILABLE","message":"Bank system is unavailable","rejectType":"SOFT","transactionRef":"FD3d78d6bdaaea39cc90","errors":[]}
```

`rejectType` tells the caller whether trying again can help:
- **`SOFT`:** yes, for example when the bank is down.
- **`HARD`:** no, for example invalid input.

Validation errors list one entry per field: `"errors":[{"field":"tenureMonths","message":"Tenure must be between 6 and 60 months"}]`.

| Outcome | HTTP | Body |
|---|---|---|
| FD opened | 200 | `status: SUCCESS` |
| Business rejection, e.g. amount 13 | 200 | `status: FAILED`, `reasonCode: INSUFFICIENT_FUNDS` |
| Bank too slow (timeout) | **202** | `status: PENDING` + `transactionRef` |
| Invalid input or missing header | 400 | `INVALID_REQUEST`, `HARD`, field errors |
| Unknown `transactionRef` on GET | 404 | `NOT_FOUND`, `HARD` |
| Bank down, or circuit breaker open | 503 | `BANK_UNAVAILABLE`, `SOFT` |
| Unexpected error | 500 | `INTERNAL_ERROR` |

---

## Sample calls: scenarios 1, 4 and 5

These are real responses from a local run.

**Scenario 1: valid request, amount 25000 → 200 SUCCESS**

```bash
curl -i -X POST http://localhost:8080/v1/deposits \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-key-001' \
  -H 'X-Client-Id: novio' \
  -d '{"customerRef":"CUST-1001","sourceAccount":"501234567890","amount":25000,"tenureMonths":12}'
```
```
HTTP/1.1 200
{"transactionRef":"FDaf83265748eb3bcaa5","status":"SUCCESS","fdAccountNumber":"FD9000001001","reasonCode":null,"maskedSourceAccount":"XXXXXXXX7890"}
```

**Scenario 4: amount 999, slow bank → 202 PENDING after ~2 seconds**

```bash
curl -i -X POST http://localhost:8080/v1/deposits \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-key-999' \
  -H 'X-Client-Id: novio' \
  -d '{"customerRef":"CUST-1001","sourceAccount":"501234567890","amount":999,"tenureMonths":12}'
```
```
HTTP/1.1 202
{"transactionRef":"FD96fefe89d2f433b781","status":"PENDING","fdAccountNumber":null,"reasonCode":null,"maskedSourceAccount":"XXXXXXXX7890"}
```

**Scenario 5: retry of scenario 4 with the same key → 200 SUCCESS, no second FD**

```bash
# Exactly the same request as scenario 4 (same Idempotency-Key)
curl -i -X POST http://localhost:8080/v1/deposits \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-key-999' \
  -H 'X-Client-Id: novio' \
  -d '{"customerRef":"CUST-1001","sourceAccount":"501234567890","amount":999,"tenureMonths":12}'
```
```
HTTP/1.1 200
{"transactionRef":"FD96fefe89d2f433b781","status":"SUCCESS","fdAccountNumber":"FD9000001002","reasonCode":null,"maskedSourceAccount":"XXXXXXXX7890"}
```

The caller can also check with the `transactionRef` from the 202 response:

```bash
curl -i http://localhost:8080/v1/deposits/FD96fefe89d2f433b781
```
```
HTTP/1.1 200
{"transactionRef":"FD96fefe89d2f433b781","status":"SUCCESS","fdAccountNumber":"FD9000001002","reasonCode":null,"maskedSourceAccount":"XXXXXXXX7890"}
```

The log for these calls has one line per request, with no bodies and no account numbers:

```
POST /v1/deposits status=200 transactionRef=FDaf83265748eb3bcaa5 outcome=SUCCESS timeMs=61
POST /v1/deposits status=202 transactionRef=FD96fefe89d2f433b781 outcome=PENDING timeMs=2014
POST /v1/deposits status=200 transactionRef=FD96fefe89d2f433b781 outcome=SUCCESS timeMs=4
GET /v1/deposits/FD96fefe89d2f433b781 status=200 transactionRef=FD96fefe89d2f433b781 outcome=SUCCESS timeMs=2
```

---

## How a create request is handled

```
Customer app → DepositController → DepositService → BankConnector → RestClient ──HTTP──▶ Fake bank
```

1. **Validate (400 `HARD` if wrong):**
   - The body annotations check: `customerRef` required, `tenureMonths` 6–60, all fields present.
   - The service checks: headers not blank, `sourceAccount` 9–18 digits, `amount ≥ deposit.min-amount`.
   - A decimal amount (e.g. `25000.5`) is rejected rather than silently truncated.
2. **Build the transactionRef:** `"FD"` + the first 18 hex characters of `UUID.nameUUIDFromBytes(X-Client-Id + ":" + Idempotency-Key)` (UUID v3). The same request always gets the same 20-character reference, and we store nothing.
3. **Ask the bank first:** `GET /transactions/{ref}`.
   - **Found:** return that result. Create is **not** called.
   - **The status check itself fails** (bank down, timeout, breaker open): 503 `SOFT`. We never create blindly.
4. **Not found:** call create (`POST /fd`). It is **never retried**.
   - `200 SUCCESS` / `200 FAILED` → 200 with that result.
   - **Read timeout → 202 PENDING.** The bank may have opened the FD; the caller checks later.
   - `409 DUPLICATE_TRANSACTION` → another request with the same key won the race. Read the status again and return the bank's result.
   - `503` or connection refused → 503 `BANK_UNAVAILABLE`, `SOFT`.

**Guiding rule:** if we cannot prove what the bank did, we answer PENDING and never guess FAILED. Every retry is safe for three reasons:
- the caller reuses the same key, so it gets the same `transactionRef`;
- we check the bank's status first;
- the bank itself refuses a repeated `transactionRef`.

---

## Walkthrough: scenarios 4 and 5, step by step

### Scenario 4: amount 999, the bank is slow

| t | Step |
|---|---|
| 0 s | `POST /v1/deposits` with `Idempotency-Key: demo-key-999`, `X-Client-Id: novio`, amount 999. `RequestLoggingFilter` starts its timer. |
| 0 s | The controller checks the headers and the body annotations; `DepositService.validate` checks account digits and the minimum amount. All pass. |
| 0 s | `transactionRef = "FD" + first 18 hex of UUIDv3("novio:demo-key-999")` = `FD96fefe89d2f433b781`. |
| 0 s | **Status first:** `GET /fake-bank/transactions/FD96…` → **404**. Nothing exists yet. The circuit breaker ignores 404, because it's a normal answer. |
| 0 s | **Create:** `POST /fake-bank/fd`. The fake bank **records the FD as SUCCESS (`FD9000001002`) immediately**, then sleeps 5 s before answering. |
| 2 s | Our **2-second read timeout** fires (`SocketTimeoutException`). The circuit breaker counts one failure. The create is **not retried**. |
| 2 s | The connector raises `REQUEST_TIMEOUT`; the service turns it into `status: PENDING` with the `transactionRef`. |
| 2 s | The controller answers **202**. The log line is `status=202 … outcome=PENDING timeMs=2014`. |
| 5 s | The fake bank finishes sleeping and answers a connection we have already given up on. The FD exists at the bank either way. |

### Scenario 5: the client retries with the same key

| Step | What happens |
|---|---|
| 1 | The same request arrives again with `Idempotency-Key: demo-key-999`. |
| 2 | Same key + same client gives the **same** `transactionRef`, `FD96fefe89d2f433b781`. Nothing needs to be stored to know this. |
| 3 | **Status first:** `GET /fake-bank/transactions/FD96…` → **200 SUCCESS, `FD9000001002`**, recorded during scenario 4. |
| 4 | Found, so the service returns it. **Create is not called, so no second FD.** |
| 5 | **200 SUCCESS.** The `fdAccountNumber` is the same FD that scenario 4 opened. |

There is a second safety net. If create were somehow called again, the bank would answer **409 DUPLICATE_TRANSACTION**, because it remembers every `transactionRef`. We would then read the status and return the same SUCCESS.

---

## Retries, timeouts and the circuit breaker

- **Timeouts (from configuration):** 1 s to connect and 2 s to read (`bank.connect-timeout`, `bank.read-timeout`).
- **Create is never retried automatically.**
  - The connector has no retry around it.
  - `SimpleClientHttpRequestFactory` sends the body in streaming mode, so the JDK never silently resends the POST.
  - `BankConnectorTest.createFdIsNeverRetriedEvenOnConnectionFailure` proves it.
- **Status reads are retried once, and only on a connection failure** (refused / reset), using Resilience4j `Retry` (bonus 1).
  - A read timeout is not retried: the bank is only slow, and a retry would just wait another 2 s.
- **Circuit breaker** (Resilience4j, one breaker for *every* bank call):
  - **Opens after 5 failed calls in a row** (503, timeout, connection error): a count-based window of 5, a minimum of 5 calls, and a 100% failure rate.
  - **While open:** stops calling the bank for **30 s** and answers `503 BANK_UNAVAILABLE` (`SOFT`) at once. Then it lets 1 trial call through; success closes it, failure opens it again.
  - **404 and 409 are ignored:** they are normal bank answers that show the bank is up. This matters because each "bank down" request (amount 500) makes two calls, a status check (404) and a create (503). If the 404 counted as a success, five failures in a row could never happen.
  - **`200 FAILED`** (insufficient funds) counts as a success: the bank answered.
- **Actuator (bonus 2):** `GET /actuator/bankcircuitbreaker` → `{"state":"CLOSED","failedCalls":1,"successfulCalls":4,"notPermittedCalls":0}`.

## Logging and masking

- `RequestLoggingFilter` writes **one line per `/v1/**` request** in a `finally` block, so failed requests are logged too: method, path, HTTP status, `transactionRef`, outcome, `timeMs`.
- **No bodies:** request and response bodies are never logged, so the source account number has no way into the log.
- **Masking in responses:** the account is masked to its last 4 digits (`XXXXXXXX7890`).
- **Test coverage:** `DepositScenariosTest` captures all console output and checks after **every** scenario that `501234567890` does not appear (scenario 11).

---

## Scenarios → automated tests

All in [`DepositScenariosTest`](src/test/java/com/eightbyte/fd/DepositScenariosTest.java). Each test runs end to end: the real app on a free port, real HTTP to our API, and real HTTP to the fake bank. The fake bank's service is a Mockito spy, so the tests can count the calls the bank really received.

| # | Scenario | Test |
|---|---|---|
| 1 | Valid request, amount 25000 | `scenario01_validRequest_returnsSuccessWithFdNumberAndMaskedAccount` |
| 2 | Same request again, same key | `scenario02_sameKeyAgain_returnsSameSuccess_bankCreateNotCalledAgain` |
| 3 | Amount 13, then retry | `scenario03_amount13_returnsFailedInsufficientFunds_retryReturnsSameResult` |
| 4 | Amount 999 (slow bank) | `scenario04_slowBank_returns202PendingWithTransactionRef` |
| 5 | Retry of scenario 4 | `scenario05_retryOfScenario4_returnsSuccessFoundThroughStatusApi_noSecondFd` |
| 6 | Amount 500 (bank down) | `scenario06_bankDown_returns503BankUnavailableSoft` |
| 7 | Bank down 5 times in a row | `scenario07_bankDownFiveTimesInARow_nextRequestAnswers503WithoutCallingTheBank` |
| 8 | Invalid input (`tenureMonths: 3`) | `scenario08_invalidInput_returns400WithFieldErrorsHard` |
| 9 | Missing `Idempotency-Key` | `scenario09_missingIdempotencyKey_returns400` |
| 10 | `GET` unknown ref | `scenario10_getUnknownRef_returns404` |
| 11 | Any scenario: no full account in logs | `scenario11_anyScenario_logsContainNoFullAccountNumber`, plus a check after every test |

**Unit and slice tests by layer:**
- `TransactionRefGeneratorTest`: checked against an independently calculated value.
- `DepositServiceTest`: every branch, using a mocked connector.
- `BankConnectorTest`: HTTP mapping, retry once, never-retry create, circuit breaker.
- `DepositControllerTest`: HTTP status codes and error shapes.
- `FakeBankServiceTest` / `FakeBankControllerTest`: the fake bank's triggers.
- `BankClientConfigTest`: the 2 s read timeout on a real socket.
- `RequestLoggingFilterTest`, `BankCircuitBreakerEndpointTest`, `CreateDepositRequestTest`, `AccountMaskerTest`, `DepositResponseTest`.

---

## Project structure

```
src/main/java/com/eightbyte/fd/
├── controller/DepositController          HTTP only: headers, @Valid body, 200 vs 202
├── service/
│   ├── DepositService                     validation, status-first flow, PENDING on timeout
│   └── TransactionRefGenerator            "FD" + 18 hex chars of UUID v3(clientId:key)
├── connector/
│   ├── BankConnector                      the two bank calls + retry + circuit breaker + error mapping
│   └── model/BankCreateFdRequest, BankFdResponse      what we send to / get back from the bank
├── config/
│   ├── BankClientConfig                   RestClient: base URL + timeouts from configuration
│   └── BankCircuitBreakerConfig           circuit breaker settings from configuration
├── logging/RequestLoggingFilter, RequestLog           one log line per request
├── actuator/BankCircuitBreakerEndpoint    GET /actuator/bankcircuitbreaker
├── common/                                CreateDepositRequest, DepositResponse, ErrorResponse,
│                                          ValidationError, AccountMasker, ErrorType, CommonApiException,
│                                          GlobalExceptionHandler
└── fakebank/                              the "external" bank, reached only over HTTP
    ├── FakeBankController, FakeBankService
    └── model/FakeBankCreateFdRequest, FakeBankFdResponse
```

Request and response classes are named *whose + what + Request/Response*:
- our API: `CreateDepositRequest` / `DepositResponse`
- our connector: `BankCreateFdRequest` / `BankFdResponse`
- the fake bank: `FakeBankCreateFdRequest` / `FakeBankFdResponse`

The fake bank shares no request or response classes with our service.

## Configuration (`application.yaml`)

| Key | Default | Meaning |
|---|---|---|
| `bank.base-url` | `http://localhost:${server.port}/fake-bank` | Where the bank is |
| `bank.connect-timeout` / `bank.read-timeout` | `1s` / `2s` | HTTP timeouts for bank calls |
| `bank.circuit-breaker.failure-threshold` | `5` | Failed bank calls in a row that open the breaker |
| `bank.circuit-breaker.open-duration` | `30s` | How long the breaker stays open |
| `deposit.min-amount` | `10` | Smallest amount allowed |
| `fake-bank.slow-response-delay` | `5s` | How long the fake bank waits for amount 999 |
| `spring.jackson.deserialization.accept-float-as-int` | `false` | Reject `25000.5` instead of truncating it to `25000` |

---

## Assumptions and decisions

1. **Fake bank error body.** The fake bank returns errors in the same shape as our API, for example `{"reasonCode":"DUPLICATE_TRANSACTION", ...}`, instead of the bare `{"code":"DUPLICATE_TRANSACTION"}` in the brief. The connector decides by **HTTP status** (404, 409, 503) only, so the behaviour is identical.
2. **The bank records the masked account and returns it.** The fake bank's create and status answers include `maskedSourceAccount` (e.g. `XXXXXXXX7890`), in addition to the fields documented in the brief.
   - **Only the masked form is kept:** the bank masks the account before saving, so even the fake bank never stores the full number.
   - **GET returns it too:** `GET /v1/deposits/{ref}` gets the masked account from the bank's record, so our service still stores nothing.
   - **PENDING is the exception:** there is no bank answer yet, so we mask the account from the incoming request.
3. **GET never returns `PENDING`.** The bank either has the transaction or it does not. If a PENDING request later shows 404, the FD was not opened, and retrying the POST with the same key is safe.
4. **Same `Idempotency-Key`, different body:** the original result is returned, because we look the reference up first. A mismatch cannot be detected without storing request data, and the bank does not return the amount.
5. **Any timeout on create means PENDING,** even a connect timeout where the request may never have arrived. This is the conservative choice: PENDING is always safe, while guessing could be wrong.
6. **If the status check fails, create is not attempted.** The answer is 503 `SOFT`.
7. **Reference format:** `X-Client-Id + ":" + Idempotency-Key` as the brief prescribes. Client `a:b` with key `c` would give the same reference as client `a` with key `b:c`; this is acceptable because client IDs are fixed, known values like `novio`. `X-Client-Id` is trusted as sent (no authentication in scope).
8. **Validation happens in two stages,** after a check for a missing header, which is reported on its own.
   - **First:** the body annotations (required fields, tenure range).
   - **Then:** the service checks (blank headers, account digits, configured minimum amount, which can't be an annotation value).
   - If both stages have errors, the service errors show up once the first ones are fixed. Within each stage, every invalid field is reported in the same 400.
9. **Amount** is a whole number (`Integer`). Decimals are rejected with 400.
10. **The circuit breaker** counts 404 and 409 as neither success nor failure (see above). Each app instance has its own breaker.
11. **The fake bank is in memory.** Its data is lost on restart.

---

## Bonus

1. **Retry the status read once on a connection failure; prove the create is never retried.**
   - Status reads use Resilience4j `Retry` (2 attempts, connection failures only).
   - `BankConnectorTest` proves the status read is retried exactly once (`getTransactionIsRetriedOnceOnConnectionFailure`).
   - It also proves the create is called exactly once even on a connection failure (`createFdIsNeverRetriedEvenOnConnectionFailure`).
2. **Circuit breaker state on Actuator:** `GET /actuator/bankcircuitbreaker`.
3. **What if two requests with the same key arrive at exactly the same time?** See below.

### Two requests with the same key at the same time

**What happens today:**
- **Same reference, both create:** both requests compute the **same** `transactionRef` and both ask the bank's status. Both may get 404, and then both call create.
- **The bank picks one winner:** it records a `transactionRef` in one atomic step (`putIfAbsent`). Exactly one create opens the FD, and the other gets **409 DUPLICATE_TRANSACTION**, which opens nothing.
- **The loser returns the winner's result:** the service reads the status again and returns it (`DepositServiceTest.duplicateOnCreateReturnsTheResultTheBankAlreadyHas`). **Both callers get the same SUCCESS response, and only one FD exists.**
- **If the winner is still slow** (amount 999), the loser still finds SUCCESS, because the bank records before it answers. If the bank ever had no record yet at that moment, we would return PENDING, which is still safe.
- **Cost:** the losing request makes two extra bank calls (create → 409, status). A 409 does not count as a circuit breaker failure.

**What would change** if we could not rely on the bank's duplicate check, or wanted to avoid the second bank call:
- **A shared lock per `transactionRef`.** The service is stateless and may run as several instances, so an in-memory lock is not enough. It would need to be shared, for example Redis `SET key NX PX <ttl>`, or a unique database row per reference.
- **How the lock would work:** the first request holds the lock while it calls the bank. The second either waits and then reads the status, or immediately answers 202 PENDING with the same `transactionRef`.
- **The trade-off:** this adds state, which the brief deliberately avoids. Today the bank's own uniqueness on `transactionRef` is the single source of truth and is enough to guarantee one FD.
