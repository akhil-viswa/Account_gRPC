package com.example.account.grpc;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AccountGrpcService extends AccountServiceGrpc.AccountServiceImplBase {
    private static final Logger log = LoggerFactory.getLogger(AccountGrpcService.class);

    private final Map<String, BigDecimal> accounts = new HashMap<>(); // guarded by "this"
    private final Map<String, PaymentRequest> payments = new ConcurrentHashMap<>();

    public AccountGrpcService() {
        accounts.put("ACC1", new BigDecimal("1000"));  // test data
        accounts.put("ACC2", new BigDecimal("500"));
    }

    @Override
    public void processPayment(PaymentRequest request, StreamObserver<PaymentResponse> observer) {
        log.info("Payment request, id={}", request.getPaymentId());
        Status error = transfer(request);
        if (error != null) {
            observer.onError(error.asRuntimeException());
            return;
        }
        observer.onNext(PaymentResponse.newBuilder()
                .setTransactionId(request.getPaymentId())
                .setStatus(TransactionStatus.SUCCESS)
                .setMessage("Payment processed")
                .build());
        observer.onCompleted();
    }

    // Check and update happen under one lock. Returns null on success.
    private synchronized Status transfer(PaymentRequest request) {
        String from = request.getFromAccount();
        String to = request.getToAccount();

        if (request.getPaymentId().isBlank() || !(request.getAmount() > 0)
                || !Double.isFinite(request.getAmount()) || from.equals(to)) {
            return Status.INVALID_ARGUMENT.withDescription("Invalid payment request");
        }

        PaymentRequest previous = payments.get(request.getPaymentId());
        if (previous != null) {
            return previous.equals(request)
                    ? null  // safe retry: don't debit again
                    : Status.ALREADY_EXISTS.withDescription("Payment ID already used");
        }

        if (!accounts.containsKey(from) || !accounts.containsKey(to)) {
            return Status.NOT_FOUND.withDescription("Account not found");
        }

        BigDecimal amount = BigDecimal.valueOf(request.getAmount());
        if (accounts.get(from).compareTo(amount) < 0) {
            return Status.FAILED_PRECONDITION.withDescription("Insufficient funds");
        }

        accounts.merge(from, amount.negate(), BigDecimal::add);
        accounts.merge(to, amount, BigDecimal::add);
        payments.put(request.getPaymentId(), request);
        return null;
    }

    @Override
    public void getTransaction(TransactionRequest request, StreamObserver<TransactionResponse> observer) {
        String id = request.getTransactionId();
        log.info("Transaction lookup, id={}", id);

        if (!payments.containsKey(id)) {
            observer.onError(Status.NOT_FOUND
                    .withDescription("No transaction found with id " + id)
                    .asRuntimeException());
            return;
        }

        observer.onNext(TransactionResponse.newBuilder()
                .setTransactionId(id)
                .setStatus(TransactionStatus.SUCCESS)
                .setMessage("Transaction found")
                .build());
        observer.onCompleted();
    }
}