package com.classicfoo.voicerecorder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Migration-safe delivery policy, independent of network connectivity. */
final class AutoDelivery {
    static boolean shouldQueue(boolean autoSend,String previousTarget,String promptId,boolean pending){
        return autoSend&&previousTarget.isEmpty()&&promptId.isEmpty()&&!pending;
    }
    static String batchId(String clipId){
        return UUID.nameUUIDFromBytes(("auto-dot-v1:"+clipId).getBytes(StandardCharsets.UTF_8)).toString();
    }
}
