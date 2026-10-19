package vn.acq.simulator.auth;



public final class PasswordPolicy {
    private PasswordPolicy() {}

    // Chỉ dùng ASCII hiển thị được, không có dấu hoặc khoảng trắng.
    public static final String PATTERN = "^(?=.*[A-Z])(?=.*[0-9])(?=.*[^A-Za-z0-9])[\\x21-\\x7E]{8,20}$";
    public static final String MESSAGE = "Mật khẩu cần 8–20 ký tự, có chữ hoa, chữ số và ký tự đặc biệt; không có dấu hoặc khoảng trắng";

    public static boolean valid(String password) {
        return password != null && password.matches(PATTERN);
    }
}
