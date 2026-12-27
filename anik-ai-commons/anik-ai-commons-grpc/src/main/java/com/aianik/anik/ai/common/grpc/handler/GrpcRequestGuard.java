package com.aianik.anik.ai.common.grpc.handler;

/**
 * Decides whether a gRPC request may reach its handler.
 */
public interface GrpcRequestGuard {

    boolean allowed(GrpcHandlerRequest request);
}
