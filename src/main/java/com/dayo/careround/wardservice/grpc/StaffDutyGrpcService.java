package com.dayo.careround.wardservice.grpc;

import com.dayo.careround.wardservice.data.models.enums.AttendanceStatus;
import com.dayo.careround.wardservice.data.repositories.AttendanceRepository;
import com.dayo.careround.wardservice.services.AttendanceService;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import net.devh.boot.grpc.server.service.GrpcService;

import java.util.List;
import java.util.UUID;

@GrpcService
@RequiredArgsConstructor
public class StaffDutyGrpcService extends StaffDutyServiceGrpc.StaffDutyServiceImplBase {

    private final AttendanceService attendanceService;
    private final AttendanceRepository attendance;

    @Override
    public void endDuty(EndDutyRequest request, StreamObserver<EndDutyResponse> responseObserver) {
        UUID staff, admin;
        try {
            staff = UUID.fromString(request.getStaffId());
            admin = UUID.fromString(request.getAdminId());
        } catch (IllegalArgumentException e) {
            responseObserver.onError(Status.INVALID_ARGUMENT.withDescription("staff_id and admin_id must be UUIDs").asRuntimeException());
            return;
        }
        List<UUID> charge = attendanceService.endDuty(staff, admin, request.getAgain());
        responseObserver.onNext(EndDutyResponse.newBuilder().setEnded(charge.isEmpty())
                .addAllChargeWardIds(charge.stream().map(UUID::toString).toList()).build());
        responseObserver.onCompleted();
    }

    @Override
    public void getDuty(GetDutyRequest request, StreamObserver<GetDutyResponse> responseObserver) {
        List<UUID> staff;
        try {
            staff = request.getStaffIdsList().stream().map(UUID::fromString).toList();
        } catch (IllegalArgumentException e) {
            responseObserver.onError(Status.INVALID_ARGUMENT.withDescription("staff_ids must be UUIDs").asRuntimeException());
            return;
        }
        GetDutyResponse.Builder reply = GetDutyResponse.newBuilder();
        attendance.findByStaffIdInAndStatus(staff, AttendanceStatus.CLOCKED_IN).forEach(a -> reply.addOnDuty(Duty.newBuilder()
                .setStaffId(a.getStaffId().toString()).setWardId(a.getWardId().toString()).setRole(a.getStaffRole().name())));
        responseObserver.onNext(reply.build());
        responseObserver.onCompleted();
    }
}
