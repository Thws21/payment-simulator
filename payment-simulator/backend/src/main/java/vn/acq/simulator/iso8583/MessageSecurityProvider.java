package vn.acq.simulator.iso8583;

// Điểm tích hợp tương lai; không có provider giả sinh PIN/MAC toàn số 0.
public interface MessageSecurityProvider {
    IsoMessage.Text encryptedPin(String credentialReference);
    IsoMessage.Text generateMac(byte[] authenticatedBytes);
    boolean verifyMac(byte[] authenticatedBytes,IsoMessage.Text mac);
}
