package vn.acq.simulator.common.persistence;

public final class UniqueConstraint {
    private UniqueConstraint() {}
    public static boolean matches(Throwable error,String constraint) {
        for(Throwable cause=error;cause!=null;cause=cause.getCause())
            if(cause instanceof org.hibernate.exception.ConstraintViolationException sql
                    && "23505".equals(sql.getSQLState()) && constraint.equals(sql.getConstraintName())) return true;
        return false;
    }
}
