package edu.zju.approval.application.web;

import edu.zju.approval.application.draft.TravelCompanionType;

public record TravelCompanionRow(int sequenceNo, TravelCompanionType companionType,
                                 Long companionUserId, String companionName) { }
