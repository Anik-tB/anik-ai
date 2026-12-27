package com.aianik.anik.ai.rpc.handler;

import com.aianik.anik.ai.ClientInstanceManager;
import com.aianik.anik.ai.common.grpc.handler.GrpcHandlerRequest;
import com.aianik.anik.ai.common.grpc.handler.GrpcRequestGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Every call from an agent node needs the id and token of an enabled app.
 */
@Component
@RequiredArgsConstructor
public class ServerRequestGuard implements GrpcRequestGuard {

    private final ClientInstanceManager instanceManager;

    @Override
    public boolean allowed(GrpcHandlerRequest request) {
        return instanceManager.validateToken(request.getAppId(), request.getToken());
    }
}
