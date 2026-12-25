package edu.zju.approval.application.web;

public enum ExpenseType {
    TRANSPORT,
    ACCOMMODATION,
    MEALS,
    PARKING_TOLLS,
    FUEL,
    TRAVEL_ALLOWANCE,
    OFFICE,
    EQUIPMENT,
    MATERIALS,
    SOFTWARE,
    COMMUNICATION,
    SHIPPING,
    PRINTING,
    TRAINING,
    CONFERENCE,
    ENTERTAINMENT,
    MARKETING,
    MAINTENANCE,
    RENT,
    UTILITIES,
    SERVICES,
    FEES,
    OTHER;

    public static boolean supports(String code) {
        for (ExpenseType type : values()) {
            if (type.name().equals(code)) {
                return true;
            }
        }
        return false;
    }
}
