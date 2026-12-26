package com.dayo.careround.wardservice.grpc;

import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.dayo.careround.authservice.grpc.StaffAccountRequest;
import com.dayo.careround.authservice.grpc.StaffAccountResponse;
import com.dayo.careround.authservice.grpc.StaffAccountServiceGrpc;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
public class StaffAccountClient {

    @GrpcClient("auth-service")
    private StaffAccountServiceGrpc.StaffAccountServiceBlockingStub accountStub;

    @Value("${app.grpc.deadline-ms:5000}")
    private long deadlineMs;

    // Fails closed: without an answer from auth-service nobody is put in charge (the exception becomes a 503).
    public boolean isActiveNurseOf(UUID userId, UUID wardId) {
        StaffAccountResponse account = accountStub.withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)
                .getStaffAccount(StaffAccountRequest.newBuilder().setUserId(userId.toString()).build());
        return account.getFound() && account.getActive() && "NURSE".equals(account.getRole()) && wardId.toString().equals(account.getWardId());
    }
}
