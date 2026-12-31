package com.classicfoo.voicerecorder;
public class AutoDeliveryTest {
    private static void check(boolean valid,String label){
        if(!valid)throw new AssertionError(label);
    }
    public static void main(String[] args){
        check(AutoDelivery.shouldQueue(true,"","",false),"new recording is queued even when offline");
        check(!AutoDelivery.shouldQueue(false,"","",false),"legacy local recording is not uploaded");
        check(!AutoDelivery.shouldQueue(true,"Big Mac","",false),"already delivered recording not repeated");
        check(!AutoDelivery.shouldQueue(true,"","prompt",false),"existing receipt or failed send not repeated");
        check(!AutoDelivery.shouldQueue(true,"","",true),"existing queued batch not duplicated");
        String first="c6b5fcda-9bdd-4da3-84a5-c7cdd5c1f9ac";
        String second="2adb77c0-070d-4aa4-915a-2a70c13fb653";
        check(AutoDelivery.batchId(first).equals(AutoDelivery.batchId(first)),"restart preserves identifier");
        check(!AutoDelivery.batchId(first).equals(AutoDelivery.batchId(second)),"separate recordings use separate batches");
        System.out.println("7 auto-delivery policy tests passed");
    }
}
