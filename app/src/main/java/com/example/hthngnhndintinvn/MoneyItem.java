package com.example.hthngnhndintinvn;

public class MoneyItem {
    private final String valueFormatted; // ví dụ "500.000"
    private final String valueWithUnit;  // ví dụ "500.000 đ"
    private final String words;          // ví dụ "Năm trăm nghìn đồng"
    private final long amount;           // ví dụ 500000

    public MoneyItem(String valueFormatted, String valueWithUnit, String words, long amount) {
        this.valueFormatted = valueFormatted;
        this.valueWithUnit = valueWithUnit;
        this.words = words;
        this.amount = amount;
    }

    public String getValueFormatted() {
        return valueFormatted;
    }

    public String getValueWithUnit() {
        return valueWithUnit;
    }

    public String getWords() {
        return words;
    }

    public long getAmount() {
        return amount;
    }

    private static MoneyItem note(String formatted, String words, long amount) {
        return new MoneyItem(formatted, formatted + " đ", words, amount);
    }

    // Đúng 9 mệnh giá mà model được train (khớp labels.txt).
    private static final MoneyItem[] NOTES = new MoneyItem[]{
            note("500.000", "Năm trăm nghìn đồng", 500000),
            note("200.000", "Hai trăm nghìn đồng", 200000),
            note("100.000", "Một trăm nghìn đồng", 100000),
            note("50.000", "Năm mươi nghìn đồng", 50000),
            note("20.000", "Hai mươi nghìn đồng", 20000),
            note("10.000", "Mười nghìn đồng", 10000),
            note("5.000", "Năm nghìn đồng", 5000),
            note("2.000", "Hai nghìn đồng", 2000),
            note("1.000", "Một nghìn đồng", 1000)
    };

    public static MoneyItem[] getStandardNotes() {
        return NOTES.clone();
    }

    /**
     * Tìm mệnh giá theo số tiền. Trả về null nếu không có
     * (KHÔNG tự đoán một mệnh giá mặc định, vì sẽ đọc sai tiền).
     */
    public static MoneyItem findByAmount(long amount) {
        for (MoneyItem note : NOTES) {
            if (note.getAmount() == amount) {
                return note;
            }
        }
        return null;
    }
}
