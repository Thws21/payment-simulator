package vn.acq.simulator.iso8583;

// Điểm tích hợp tương lai; không có provider giả sinh PIN/MAC toàn số 0.
public interface MessageSecurityProvider {
    // Provider cũ không có bằng chứng tương thích thì mặc định không hỗ trợ key ref nào.
    default String providerReference(){return null;}
    default boolean supportsPinKeyReference(String reference){return false;}
    default boolean supportsMacKeyReference(String reference){return false;}
    default IsoMessage.Text encryptedPin(String credentialReference,String keyReference){throw new UnsupportedOperationException("KEY_REFERENCE_REQUIRED");}
    default IsoMessage.Text generateMac(byte[] authenticatedBytes,String keyReference){throw new UnsupportedOperationException("KEY_REFERENCE_REQUIRED");}
    IsoMessage.Text encryptedPin(String credentialReference);
    IsoMessage.Text generateMac(byte[] authenticatedBytes);
    boolean verifyMac(byte[] authenticatedBytes,IsoMessage.Text mac);
}
