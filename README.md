# Account gRPC Service

A Spring Boot gRPC account service that supports payment processing and transaction lookup. The service uses protobuf-generated Java classes and is available on port `9091`.

## Technology Stack

- Java 21
- Spring Boot 4.2.1
- Spring gRPC server
- Protocol Buffers / gRPC Java
- Maven
- Lombok

## Prerequisites

Install the following tools before running the service:

| Tool | Minimum version | Check command |
| --- | --- | --- |
| Java JDK | 21 | `java -version` |
| Maven | 3.9 | `mvn -version` |
| gRPC client (optional) | - | `grpcurl -version` |

Java dependencies are managed by Maven and do not need to be installed separately. Maven downloads the dependencies and generated gRPC classes from the configured Maven repositories.

The Maven wrapper is included, so Maven can be run without a global installation:

```bash
./mvnw --version
```

On Windows, use `mvnw.cmd`.

## Build

```bash
./mvnw clean install
```

This command:

1. Downloads all Maven dependencies.
2. Generates Java and gRPC classes from `src/main/proto/account_service.proto`.
3. Compiles the application.
4. Runs the tests.

For a compile-only build:

```bash
./mvnw clean compile
```

## Run the Server

```bash
./mvnw spring-boot:run
```

The server listens on:

- gRPC: `localhost:9091`
- HTTP application port: `localhost:8081`

Server reflection is enabled, so tools such as `grpcurl` can discover the service without a local copy of the `.proto` file.

Stop the server with `Ctrl+C`.

To build and run the executable JAR:

```bash
./mvnw clean package
java -jar target/Account_Service-0.0.1-SNAPSHOT.jar
```

## API Reference

Package: `account`

Service: `account.AccountService`

### ProcessPayment

RPC signature:

```protobuf
rpc ProcessPayment(PaymentRequest) returns (PaymentResponse);
```

`PaymentRequest` inputs:

| Field | Proto type | Required | Description |
| --- | --- | --- | --- |
| `payment_id` | `string` | Yes | Unique payment identifier; used as the transaction identifier |
| `from_account` | `string` | Yes | Source account identifier |
| `to_account` | `string` | Yes | Destination account identifier |
| `amount` | `int64` | Yes | Positive transfer amount in paise |
| `currency` | `string` | No | Currency code, such as `INR` |

The in-memory test accounts are:

| Account | Initial balance |
| --- | --- |
| `ACC1` | `1000` paise |
| `ACC2` | `500` paise |

Example successful payment:

```json
{
  "payment_id": "PAY-001",
  "from_account": "ACC1",
  "to_account": "ACC2",
  "amount": "100",
  "currency": "INR"
}
```

Example response:

```json
{
  "transaction_id": "PAY-001",
  "status": "SUCCESS",
  "message": "Payment processed"
}
```

The service accepts a repeated request with the same payment ID and request body as a safe retry. Reusing a payment ID with different values returns `ALREADY_EXISTS`.

### GetTransaction

RPC signature:

```protobuf
rpc GetTransaction(TransactionRequest) returns (TransactionResponse);
```

`TransactionRequest` input:

| Field | Proto type | Required | Description |
| --- | --- | --- | --- |
| `transaction_id` | `string` | Yes | Payment or transaction identifier |

Example:

```json
{
  "transaction_id": "PAY-001"
}
```

Example response:

```json
{
  "transaction_id": "PAY-001",
  "status": "SUCCESS",
  "message": "Transaction found"
}
```

### Transaction Statuses

| Status | Description |
| --- | --- |
| `TRANSACTION_STATUS_UNSPECIFIED` | Default/unspecified status |
| `PROCESSING` | Payment is being processed |
| `SUCCESS` | Payment or transaction lookup succeeded |
| `FAILED` | Payment failed |

## Test with grpcurl

Install `grpcurl`, then start the server and use the following commands.

List the available services:

```bash
grpcurl -plaintext localhost:9091 list
```

Describe the account service:

```bash
grpcurl -plaintext localhost:9091 describe account.AccountService
```

Process a payment:

```bash
grpcurl -plaintext -d '{
  "payment_id": "PAY-001",
  "from_account": "ACC1",
  "to_account": "ACC2",
  "amount": "100",
  "currency": "INR"
}' localhost:9091 account.AccountService/ProcessPayment
```

Look up the transaction:

```bash
grpcurl -plaintext -d '{
  "transaction_id": "PAY-001"
}' localhost:9091 account.AccountService/GetTransaction
```

If server reflection is disabled or unavailable, provide the proto file:

```bash
grpcurl -plaintext -import-path src/main/proto -proto account_service.proto \
  -d '{"transaction_id":"PAY-001"}' \
  localhost:9091 account.AccountService/GetTransaction
```

## Create a Java gRPC Client

The Maven build generates client and server classes in `target/generated-sources/protobuf`.

Add the gRPC client dependencies to another Spring Boot project's `pom.xml`:

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-grpc-client</artifactId>
</dependency>

<dependency>
    <groupId>org.projectlombok</groupId>
    <artifactId>lombok</artifactId>
    <optional>true</optional>
</dependency>
```

Copy `src/main/proto/account_service.proto` into the client project at `src/main/proto/account_service.proto`, and add the OS-aware protobuf and gRPC Maven plugin configuration from this repository's `pom.xml`. The generated blocking client type is `AccountServiceGrpc.AccountServiceBlockingStub`.

Example client code:

```java
import com.example.account.grpc.AccountServiceGrpc;
import com.example.account.grpc.PaymentRequest;
import com.example.account.grpc.PaymentResponse;
import com.example.account.grpc.TransactionRequest;
import com.example.account.grpc.TransactionResponse;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;

public class AccountGrpcClient {
    public static void main(String[] args) {
        ManagedChannel channel = ManagedChannelBuilder
                .forAddress("localhost", 9091)
                .usePlaintext()
                .build();

        AccountServiceGrpc.AccountServiceBlockingStub client =
                AccountServiceGrpc.newBlockingStub(channel);

        PaymentResponse payment = client.processPayment(
                PaymentRequest.newBuilder()
                        .setPaymentId("PAY-JAVA-001")
                        .setFromAccount("ACC1")
                        .setToAccount("ACC2")
                        .setAmount(100)
                        .setCurrency("INR")
                        .build());

        System.out.println("Payment: " + payment);

        TransactionResponse transaction = client.getTransaction(
                TransactionRequest.newBuilder()
                        .setTransactionId("PAY-JAVA-001")
                        .build());

        System.out.println("Transaction: " + transaction);

        channel.shutdownNow();
    }
}
```

For TLS-enabled deployments, replace `usePlaintext()` with channel TLS configuration and use the appropriate trust certificates.

## Error Responses

The service returns gRPC status errors for invalid or unsuccessful operations:

| gRPC status | When it occurs |
| --- | --- |
| `INVALID_ARGUMENT` | Missing payment ID, non-positive amount, source equals destination |
| `NOT_FOUND` | Account or transaction does not exist |
| `ALREADY_EXISTS` | Payment ID is reused with different request data |
| `FAILED_PRECONDITION` | Source account has insufficient funds |

## Project Structure

```text
src/main/java/
  com/example/account/
    AccountApplication.java
    grpc/AccountGrpcService.java
src/main/proto/account_service.proto
src/main/resources/application.yaml
pom.xml
```

## Configuration

The default ports are defined in `src/main/resources/application.yaml`:

```yaml
server:
  port: 8081

spring:
  grpc:
    server:
      port: 9091
      reflection:
        enabled: true
```

Override the gRPC port at startup:

```bash
./mvnw spring-boot:run -Dspring-boot.run.arguments="--spring.grpc.server.port=9092"
```
