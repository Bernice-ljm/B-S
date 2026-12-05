package edu.zju.approval.application.draft;

public record TravelCompanion(long id, long travelApplicationId, int sequenceNo,
                              TravelCompanionType companionType, Long companionUserId,
                              String companionName) {
}
