package com.luca.geelykeyradar;

import android.app.appfunctions.AppFunctionException;
import android.app.appfunctions.AppFunctionService;
import android.app.appfunctions.ExecuteAppFunctionRequest;
import android.app.appfunctions.ExecuteAppFunctionResponse;
import android.app.appsearch.GenericDocument;
import android.content.pm.SigningInfo;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.OutcomeReceiver;

/**
 * Android 16 App Functions 入口（小V 等系统级 Agent 可发现）。
 *
 * 解锁函数永远不直接车控，只发确认通知；上锁与状态查询复用与界面相同的
 * AssistantCommandPolicy 安全门控。
 */
public final class AssistantAppFunctionService extends AppFunctionService {
    static final String FUNCTION_STATUS = "vehicle_status";
    static final String FUNCTION_LOCK = "lock_vehicle";
    static final String FUNCTION_UNLOCK = "unlock_vehicle";

    @Override
    public void onExecuteFunction(ExecuteAppFunctionRequest request, String callingPackage,
                                  SigningInfo callingPackageSigningInfo,
                                  CancellationSignal cancellationSignal,
                                  OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException> callback) {
        if (callback == null) return;
        String functionId = request == null ? "" : request.getFunctionIdentifier();
        new Handler(Looper.getMainLooper()).post(() -> {
            if (cancellationSignal != null && cancellationSignal.isCanceled()) {
                callback.onError(new AppFunctionException(
                        AppFunctionException.ERROR_CANCELLED, "请求已取消"));
                return;
            }
            try {
                execute(functionId, callback);
            } catch (Throwable error) {
                callback.onError(new AppFunctionException(
                        AppFunctionException.ERROR_APP_UNKNOWN_ERROR,
                        error.getClass().getSimpleName()));
            }
        });
    }

    private void execute(String functionId,
                         OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException> callback) {
        PassiveKeyService service = PassiveKeyService.current();
        if (FUNCTION_STATUS.equals(functionId)) {
            PassiveKeyService.Status status = service == null ? null : service.getStatus();
            callback.onResult(result(AssistantCommandSupport.statusText(service, status, this)));
            return;
        }
        if (FUNCTION_LOCK.equals(functionId)) {
            callback.onResult(result(AssistantCommandSupport.execute(service,
                    AssistantCommandPolicy.Command.LOCK, this)));
            return;
        }
        if (FUNCTION_UNLOCK.equals(functionId)) {
            callback.onResult(result(AssistantConfirmationNotifier
                    .requestUnlockConfirmation(this)));
            return;
        }
        callback.onError(new AppFunctionException(
                AppFunctionException.ERROR_FUNCTION_NOT_FOUND, "未知函数：" + functionId));
    }

    private static ExecuteAppFunctionResponse result(String value) {
        GenericDocument document = new GenericDocument.Builder<>(
                "geely_assistant", "result", "GeelyAssistantResult")
                .setPropertyString(ExecuteAppFunctionResponse.PROPERTY_RETURN_VALUE,
                        value == null ? "" : value)
                .build();
        return new ExecuteAppFunctionResponse(document);
    }
}
