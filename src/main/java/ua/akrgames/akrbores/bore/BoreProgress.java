package ua.akrgames.akrbores.bore;

public record BoreProgress(int bores, double completed, double total) {
    public BoreProgress add(BoreProgress other) {
        return new BoreProgress(bores + other.bores, completed + other.completed, total + other.total);
    }

    public double fraction() {
        return total <= 0 ? 1.0 : Math.max(0.0, Math.min(1.0, completed / total));
    }
}
