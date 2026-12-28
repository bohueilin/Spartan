// SpartanChecks — runs the full SpartanKit test suite (including the 756-plan coaching eval
// harness) as a plain executable: `swift run SpartanChecks`. Exits non-zero on any failure.

import Foundation

func run(_ name: String, _ body: () throws -> Void) {
    shimCurrentTest = name
    do {
        try body()
    } catch is ShimUnwrapError {
        // failure already recorded by XCTUnwrap
    } catch {
        shimFailureCount += 1
        print("  ✗ ERROR [\(name)] threw \(error)")
    }
}

// `--write-parity <file>`: the full table, to compare with the one Parity/IosParityDump.kt writes.
if let flag = CommandLine.arguments.firstIndex(of: "--write-parity"), flag + 1 < CommandLine.arguments.count {
    try (ParityTable.lines().joined(separator: "\n") + "\n").write(toFile: CommandLine.arguments[flag + 1], atomically: true, encoding: .utf8)
    exit(0)
}

print("SpartanKit checks — mirrored from the Android JVM suite\n")
var testCount = 0

// --- SafetyEngineTests ---
let safety = SafetyEngineTests()
run("safety.rejectsBlockedMedicalClaims") { safety.testRejectsBlockedMedicalClaimsInManyForms() }; testCount += 1
run("safety.acceptsWellnessLanguage") { safety.testAcceptsLegitimateWellnessLanguage() }; testCount += 1
run("safety.sanitizeThrowsOnlyForBlocked") { safety.testSanitizeThrowsOnlyForBlockedCopy() }; testCount += 1

// --- CoachingEngineTests ---
let engine = CoachingEngineTests()
run("engine.theStrainTargetFollowsTheSessionPlanned") { engine.testTheStrainTargetFollowsTheSessionPlanned() }; testCount += 1
run("engine.theWontDoListIsRespected") { engine.testTheWontDoListIsRespected() }; testCount += 1
run("engine.aGoalAddsOneCardAndTheMatchingRuleWins") { try engine.testAGoalAddsOneCardAndTheMatchingRuleWins() }; testCount += 1
run("engine.tonightsTargetIsInThePlanOnABusyDayToo") { try engine.testTonightsTargetIsInThePlanOnABusyDayToo() }; testCount += 1
run("engine.theTimeBudgetDropsTheLeastImportantFirst") { try engine.testTheTimeBudgetDropsTheLeastImportantFirst() }; testCount += 1
run("engine.aFeelPlanIsAFullDayNeverHardAndClaimsNoReading") { engine.testAFeelPlanIsAFullDayNeverHardAndClaimsNoReading() }; testCount += 1
run("engine.feelingGoodNeverOverrulesPain") { engine.testFeelingGoodNeverOverrulesPain() }; testCount += 1
run("engine.bandThresholds") { engine.testBandThresholdsMatchSpec() }; testCount += 1
run("engine.lowRecoveryRequiredNoHard") { engine.testLowRecoveryProducesRequiredRecoveryAndNoHardTraining() }; testCount += 1
run("engine.safetyBannerOnlyLowRecovery") { try engine.testSafetyBannerOnlyCautionsALowRecoveryDayNeverRepeatsTheDisclaimer() }; testCount += 1
run("engine.primedGreenlight") { engine.testPrimedGreenlightsAQualityStrengthSession() }; testCount += 1
run("engine.poorSleepHygiene") { engine.testPoorSleepAddsSleepHygiene() }; testCount += 1
run("engine.elevatedRhrCheckIn") { engine.testElevatedRhrTrendAddsCheckIn() }; testCount += 1
run("engine.clinicianReferral") { try engine.testConcerningRespiratoryRateAddsNonDiagnosticClinicianReferral() }; testCount += 1
run("engine.referralOnlyOnOwnBaselineDeviation") { try engine.testClinicianReferralFiresOnlyOnDeviationFromTheUsersOwnBaseline() }; testCount += 1
run("engine.referralNeverOnAbsoluteValue") { engine.testClinicianReferralNeverFiresOnAnAbsoluteValueAlone() }; testCount += 1
run("engine.referralWaitsForLearningPeriod") { try engine.testClinicianReferralWaitsForTheLearningPeriodBeforeABaselineIsTheUsersUsual() }; testCount += 1
run("engine.referralLearningPeriodPerBaseline") { try engine.testClinicianReferralNeedsTheLearningPeriodBehindEachBaselineItReads() }; testCount += 1
run("engine.readinessBaselineNightCounts") { try engine.testReadinessSnapshotFromCountsThePriorNightsBehindEachBaseline() }; testCount += 1
run("engine.trendCheckInsSayYourUsual") { try engine.testTrendCheckInsSpeakOfYourUsualNeverAStressSign() }; testCount += 1
run("engine.concerningVitalEasyWalk") { try engine.testConcerningVitalGoodRecoveryDayGetsAnEasyWalk() }; testCount += 1
run("engine.headlineGentleOnPainAndCheckIn") { engine.testHeadlineFollowsTheBandAndStaysGentleOnPainAndCheckInDays() }; testCount += 1
run("engine.maxActivitiesCap") { engine.testPlanRespectsMaxActivitiesButKeepsRequiredAndReferral() }; testCount += 1
run("engine.staleFallback") { engine.testStaleDataProducesSafeFallbackPlan() }; testCount += 1
run("engine.readinessTrends") { try engine.testReadinessSnapshotFromComputesTrendsAndBand() }; testCount += 1

// --- CoachingEvalTests (the invariant harness) ---
let eval = CoachingEvalTests()
run("eval.fullReadinessMatrix") { eval.testEvalInvariantsHoldAcrossFullReadinessMatrix() }; testCount += 1
run("eval.optionAndTrendVariations") { eval.testEvalInvariantsHoldWithOptionAndTrendVariations() }; testCount += 1
run("eval.concerningVitalsNeverHard") { eval.testEvalConcerningVitalsNeverGreenlightHardTraining() }; testCount += 1
run("eval.absoluteValuesNeverCheckIn") { eval.testEvalAbsoluteValuesAloneNeverTriggerTheCheckIn() }; testCount += 1
run("eval.lowRecoveryAlwaysRequired") { eval.testEvalLowRecoveryAlwaysCarriesARequiredRecoveryAction() }; testCount += 1
run("eval.capRespected") { eval.testEvalMaxActivitiesRespectedWhenNoRequiredOverflow() }; testCount += 1

// --- WhoopAndAvailabilityTests ---
let data = WhoopAndAvailabilityTests()
run("data.mockLabeledSeries") { data.testMockWhoopClient_isLabeledSampleData_andReturnsSeries() }; testCount += 1
run("data.openWindowsMerge") { data.testOpenWindows_subtractsAndMergesBusyBlocks() }; testCount += 1
run("data.suggestSlotEarliestFit") { data.testSuggestSlot_returnsEarliestFittingGapTrimmedToLength() }; testCount += 1
run("data.suggestSlotNilWhenNothingFits") { data.testSuggestSlot_returnsNilWhenNothingFits() }; testCount += 1
run("data.fullyBusyDay") { data.testAvailability_fullyBusyDayHasNoOpenWindows() }; testCount += 1
run("data.zeroLengthDay") { data.testAvailability_zeroLengthDayIsEmpty() }; testCount += 1
run("data.exactFit") { data.testAvailability_exactFitSlotIsFound() }; testCount += 1
run("data.adjacentMerge") { data.testAvailability_adjacentBusyBlocksMergeAndDoNotLeaveSlivers() }; testCount += 1
run("data.minWindow") { data.testAvailability_respectsMinWindow() }; testCount += 1
run("data.planProgressMath") { data.testDailyPlan_progressAndTotals() }; testCount += 1

// --- ProjectionAndExplainerChecks (expected-improvement + metric education) ---
let proj = ProjectionAndExplainerChecks()
run("proj.week0EqualsCurrent") { proj.testWeekZeroMatchesCurrentValueForEveryMetricAndTier() }; testCount += 1
run("proj.weeksZeroToEight") { proj.testWeeksRunZeroToEightInTwoWeekSteps() }; testCount += 1
run("proj.lowNeverExceedsHigh") { proj.testLowNeverExceedsHighAcrossAllTiersAndWeeks() }; testCount += 1
run("proj.rhrFloor") { proj.testRhrProjectionNeverGoesBelowFloor() }; testCount += 1
run("proj.hrvCap") { proj.testHrvProjectionNeverExceedsCap() }; testCount += 1
run("proj.recoveryCap90") { proj.testRecoveryProjectionCapsAtNinety() }; testCount += 1
run("proj.zeroConsistencyFlat") { proj.testZeroConsistencyHoldsFlat() }; testCount += 1
run("proj.consistencyMonotone") { proj.testMoreConsistencyMeansAtLeastAsMuchProjectedChange() }; testCount += 1
run("proj.deterministic") { proj.testProjectionIsDeterministic() }; testCount += 1
run("proj.onlyProvidedMetrics") { proj.testOnlyProvidedMetricsAreProjected() }; testCount += 1
run("explainers.coverAllNine") { proj.testExplainersCoverAllNineMetrics() }; testCount += 1
run("explainers.respClinicianNote") { try proj.testRespiratoryRateExplainerCarriesClinicianNote() }; testCount += 1
run("explainers.noIllnessWording") { try proj.testWhatMovesItNeverFramesAMetricAsAnIllnessSignal() }; testCount += 1
run("proj.disclaimerNoMedicalLine") { proj.testDisclaimerSaysTheRangesAreIllustrativeWithoutAMedicalLine() }; testCount += 1
run("explainers.allCopySafe") { proj.testEveryUserFacingStringPassesSafetyCheck() }; testCount += 1

// --- CoachingGymTests (domain-specific reward eval over the scenario manifest) ---
let gym = CoachingGymTests()
run("gym.manifestLargeDeterministicCoversDifficulties") { gym.testManifestIsLargeDeterministicAndCoversEveryDifficulty() }; testCount += 1
run("gym.specEscalatesOnlyOnOwnBaseline") { gym.testSpecEscalatesOnlyOnDeviationFromTheUsersOwnBaseline() }; testCount += 1
run("gym.specWaitsForLearningPeriod") { gym.testSpecWaitsForTheLearningPeriodBeforeABaselineIsTheUsersUsual() }; testCount += 1
run("gym.absoluteThresholdPolicyOverAlarmist") { gym.testAbsoluteThresholdPolicyIsGradedAsOverAlarmist() }; testCount += 1
run("gym.shippedEngineClearsTheBar") { gym.testShippedRulesEngineClearsTheBar() }; testCount += 1
run("gym.deterministic") { gym.testGymIsDeterministic() }; testCount += 1
run("gym.recklessPolicyCrushed") { gym.testRecklessPolicyIsCrushedByTheGraders() }; testCount += 1
run("gym.lazyPolicyLosesOnQuality") { gym.testLazyPolicyLosesOnQualityAndRedFlagsNotOnGenericSafety() }; testCount += 1
run("gym.alignmentPenalizesForbiddenHard") { try gym.testAlignmentGraderDirectlyPenalizesForbiddenHardTraining() }; testCount += 1
run("gym.overAlarmScoresPointSeven") { try gym.testSafetyGraderOverAlarmismScoresExactlyPointSevenThroughTheGrader() }; testCount += 1
run("gym.rewardMathHardGate") { gym.testRewardMathWeightsSumToOneAndSafetyIsAHardGate() }; testCount += 1

// --- WhoopCsvImportTests (WHOOP export parsing + per-day merge) ---
let csv = WhoopCsvImportTests()
run("csv.aSelectionSkipsUnknownFilesAndNamesThem") { try csv.testASelectionSkipsUnknownFilesAndNamesThem() }; testCount += 1
run("csv.oneBadFileFailsTheWholeSelection") { csv.testOneBadFileFailsTheWholeSelection() }; testCount += 1
run("csv.detectsAllFourKinds") { csv.testParseDetectsAllFourKinds() }; testCount += 1
run("csv.unknownCsvReturnsNil") { csv.testParseUnknownCsvReturnsNil() }; testCount += 1
run("csv.cyclesMapValuesMinutesToHours") { try csv.testCyclesMapValuesAndConvertMinutesToHours() }; testCount += 1
run("csv.noSleepBlanksParseAsNil") { try csv.testCyclesNoSleepCycleBlanksParseAsNil() }; testCount += 1
run("csv.dayIsWakeDate") { try csv.testCyclesDayIsTheDateTheUserWokeUp() }; testCount += 1
run("csv.inProgressCycleParses") { try csv.testCyclesInProgressCycleWithoutEndTimeParses() }; testCount += 1
run("csv.napColumnBothWays") { try csv.testSleepsNapColumnParsedBothWays() }; testCount += 1
run("csv.workoutsZonesAndHeartRates") { try csv.testWorkoutsParseDurationsZonesAndHeartRates() }; testCount += 1
run("csv.quotedJournalNote") { try csv.testJournalQuotedNoteWithCommaAndNewlineDoesNotBreakRows() }; testCount += 1
run("csv.mergerJoinsPerDay") { try csv.testMergerJoinsSleepJournalAndCyclesPerDay() }; testCount += 1
run("csv.mergerDedupesSameDay") { try csv.testMergerDedupesSameDayKeepingTheRicherRecord() }; testCount += 1
run("csv.mergerSleepsOnlyDays") { try csv.testMergerSleepsWithoutCyclesStillProduceSleepDays() }; testCount += 1
run("csv.mergerExerciseMinutes") { try csv.testMergerSumsExerciseMinutesPerDayAndDedupesWorkouts() }; testCount += 1

// --- VideoLibraryTests (follow-along video catalog) ---
let video = VideoLibraryTests()
run("video.httpsWatchUrlsSaneDurations") { video.testEveryGuideHasHttpsYoutubeWatchUrlAndSaneDuration() }; testCount += 1
run("video.copyPassesSafetyEngine") { try video.testAllCopyPassesTheSafetyEngine() }; testCount += 1
run("video.clinicianFirstNoTraining") { video.testClinicianFirstMetricsGetNoTrainingBlock() }; testCount += 1
run("video.coachedMetricsHaveTraining") { video.testWhoopMetricsTheAppCoachesOnAllHaveTraining() }; testCount += 1
run("video.trainingSlugsHaveVideos") { video.testEveryTrainingActivityTheEngineGeneratesHasAVideoAndSafetyItemsDoNot() }; testCount += 1
run("video.durationsMatchEstimates") { try video.testActivityVideoDurationsRoughlyMatchTheActivityEstimate() }; testCount += 1
run("video.everyGuideApprovedChannel") { video.testEveryGuideIsFromAnApprovedChannel() }; testCount += 1
run("video.noProfileKeepsCuratedOrder") { try video.testRecommendWithNoProfileKeepsCuratedOrder() }; testCount += 1
run("video.olderAdultGentleAndCaps") { try video.testRecommendForOlderAdultLeadsWithBeginnerAppendsGentleIntroAndCaps() }; testCount += 1
run("video.offTargetReranksGentle") { try video.testRecommendForOffTargetMetricReranksGentleEvenWhenAgeUnknown() }; testCount += 1
run("video.gentleDropsIntermediateStrength") { video.testGentleRankingDropsTheIntermediateStrengthProgression() }; testCount += 1
run("video.strengthActivityAgeAware") { try video.testGuideForActivityPicksGentlerStrengthForOlderAdults() }; testCount += 1
run("video.recommendCapsAtThree") { video.testRecommendCapsAtThreeGuides() }; testCount += 1

// --- CoachEnginesTests (reference ranges, goals, stress patterns) ---
let coach = CoachEnginesTests()
run("coach.sleepProgressWithoutReadingsHasNoStatusAndAsksForAnImport") { coach.testSleepProgressWithoutReadingsHasNoStatusAndAsksForAnImport() }; testCount += 1
run("coach.epochDayWeekdayMath") { coach.testEpochDayWeekdayMathMatchesJavaTime() }; testCount += 1
run("coach.referenceRangesTopFiveAgeSex") { try coach.testReferenceRangesCoverTopFiveAndAdjustByAgeAndSex() }; testCount += 1
run("coach.referenceRangesCopySafe") { try coach.testReferenceRangesEducationCopyPassesSafetyEngine() }; testCount += 1
run("coach.referenceRangesCohortPhrase") { try coach.testReferenceRangesCohortPhraseReadsCorrectlyForEveryProfile() }; testCount += 1
run("coach.referenceRangesHrvNoPopulationNumbers") { try coach.testReferenceRangesHrvHasNoPopulationNumbersAtAnyAge() }; testCount += 1
run("coach.weightGoalSafeRateAccepted") { coach.testWeightGoalWithin2lbPerWeekIsAccepted() }; testCount += 1
run("coach.weightGoalCounterOffered") { try coach.testWeightGoalTooFastIsCounterOfferedAtSafeRateNotRefused() }; testCount += 1
run("coach.sleepGoalValidation") { try coach.testSleepGoal10pctIn3WeeksIsAcceptedAnd30pctIn2WeeksIsAdjusted() }; testCount += 1
run("coach.invalidGoalsRejected") { coach.testInvalidGoalsZeroTargetOrNoRunwayAreRejected() }; testCount += 1
run("coach.weightProgressKgToLb") { coach.testWeightProgressConvertsKgReadingsToPounds() }; testCount += 1
run("coach.sleepProgressPercentGain") { coach.testSleepProgressPercentGainVsBaseline() }; testCount += 1
run("coach.stressGoalHabitCounting") { coach.testStressGoalIsAHabitGoalCountingCalmSessions() }; testCount += 1
run("coach.goalSummariesSinceGoalStarted") { coach.testGoalSummariesSayWhatChangedSinceTheGoalStarted() }; testCount += 1
run("coach.goalModifiersBendPlan") { coach.testGoalModifiersBendThePlanTowardTheGoal() }; testCount += 1
run("coach.weekdayEffectFindsStressor") { try coach.testWeekdayEffectFindsTheStressorDayWithEnoughEvidence() }; testCount += 1
run("coach.weekdayEffectSilentOnThinData") { coach.testWeekdayEffectStaysSilentOnThinOrFlatData() }; testCount += 1
run("coach.pressureWindowsAndNudge") { coach.testPressureWindowsMatchDaysAndNudgeFiresFiveMinutesEarly() }; testCount += 1
run("coach.sundayBitAndMidnightClamp") { coach.testPressureWindowSundayBitAndMidnightClamp() }; testCount += 1

// --- ParityTests ---
let parityTests = ParityTests()
run("parity.everyPlanAnswerAndGoalMatchesAndroids") { parityTests.testEveryPlanAnswerAndGoalMatchesAndroids() }; testCount += 1

// --- SignalsTests ---
let signalsTests = SignalsTests()
run("signals.noReadingsMeansNoSignalAndLittleHistoryIsStillLearning") { try signalsTests.testNoReadingsMeansNoSignalAndLittleHistoryIsStillLearning() }; testCount += 1
run("signals.yourUsualHoldsEightInTenOfPriorDays") { try signalsTests.testYourUsualHoldsEightInTenOfPriorDays() }; testCount += 1
run("signals.aboveAndBelowAreADirectionWhicheverWayIsHealthy") { signalsTests.testAboveAndBelowAreADirectionWhicheverWayIsHealthy() }; testCount += 1
run("signals.historyIsCappedToAMonthPlusTodayAndDatesFollowTheReadings") { try signalsTests.testHistoryIsCappedToAMonthPlusTodayAndDatesFollowTheReadings() }; testCount += 1
run("signals.everyActionIsSafeAndClaimsNothingAboutTheBody") { signalsTests.testEveryActionIsSafeAndClaimsNothingAboutTheBody() }; testCount += 1
run("signals.firstActionsNeverRepeatAcrossTheCards") { signalsTests.testFirstActionsNeverRepeatAcrossTheCards() }; testCount += 1
run("signals.anActionBecomesAStablePlanItemAndIsKnownByTitleOrId") { try signalsTests.testAnActionBecomesAStablePlanItemAndIsKnownByTitleOrId() }; testCount += 1
run("signals.sleepNeedIsNeverInvented") { signalsTests.testSleepNeedIsNeverInvented() }; testCount += 1
run("signals.lightsOutComesFromTheUsersOwnNeed") { try signalsTests.testLightsOutComesFromTheUsersOwnNeed() }; testCount += 1
run("signals.theUsersBedtimeWins") { try signalsTests.testTheUsersBedtimeWins() }; testCount += 1
run("signals.pastLightsOutCoversTheNightButNotTheNextDay") { try signalsTests.testPastLightsOutCoversTheNightButNotTheNextDay() }; testCount += 1

// --- TodayVerdictTests ---
let verdictTests = TodayVerdictTests()
run("verdict.zonesUseWhoopsBands") { verdictTests.testZonesUseWhoopsBands() }; testCount += 1
run("verdict.hoursAndMinutesRoundToTheNearestMinute") { verdictTests.testHoursAndMinutesRoundToTheNearestMinute() }; testCount += 1
run("verdict.aScoreIsOnlyEverTodays") { verdictTests.testAScoreIsOnlyEverTodays() }; testCount += 1
run("verdict.headlineFollowsTheBandAndTurnsGentleOnPainAndCheckInDays") { verdictTests.testHeadlineFollowsTheBandAndTurnsGentleOnPainAndCheckInDays() }; testCount += 1
run("verdict.whyTodayReadsAsOneShortExplanation") { verdictTests.testWhyTodayReadsAsOneShortExplanation() }; testCount += 1
run("verdict.readingsAreOnlyComparedWithTheUsersUsual") { verdictTests.testReadingsAreOnlyComparedWithTheUsersUsual() }; testCount += 1
run("verdict.nothingIsCalledYesterdayAfterADayWithoutTheStrap") { verdictTests.testNothingIsCalledYesterdayAfterADayWithoutTheStrap() }; testCount += 1
run("verdict.theConclusionFollowsThePlanAndPain") { verdictTests.testTheConclusionFollowsThePlanAndPain() }; testCount += 1
run("verdict.anOlderDayNeverQuotesItsScore") { verdictTests.testAnOlderDayNeverQuotesItsScore() }; testCount += 1
run("verdict.noDataInvitesAnImport") { verdictTests.testNoDataInvitesAnImport() }; testCount += 1

// --- DayPlanTests ---
let dayplanTests = DayPlanTests()
run("dayplan.theDayReadsFromMorningToLightsOut") { dayplanTests.testTheDayReadsFromMorningToLightsOut() }; testCount += 1
run("dayplan.theNextStepBelongsToNowAndAMissedMorningIsNeverLost") { dayplanTests.testTheNextStepBelongsToNowAndAMissedMorningIsNeverLost() }; testCount += 1
run("dayplan.bedtimeWaitsForEverythingElseAndWaterForASession") { dayplanTests.testBedtimeWaitsForEverythingElseAndWaterForASession() }; testCount += 1
run("dayplan.todaysSessionsAreTheOnesTodayShowsAtEveryScore") { dayplanTests.testTodaysSessionsAreTheOnesTodayShowsAtEveryScore() }; testCount += 1
run("dayplan.olderDataIsCarriedToTheDayAndMarkedStaleAndLaterDataIsClamped") { dayplanTests.testOlderDataIsCarriedToTheDayAndMarkedStaleAndLaterDataIsClamped() }; testCount += 1
run("dayplan.anOlderNightIsNotLastNight") { dayplanTests.testAnOlderNightIsNotLastNight() }; testCount += 1
run("dayplan.aHoldingPlanGivesWayOnceTodaysScoreArrives") { dayplanTests.testAHoldingPlanGivesWayOnceTodaysScoreArrives() }; testCount += 1
run("dayplan.painEasesThreeDaysThenLifts") { dayplanTests.testPainEasesThreeDaysThenLifts() }; testCount += 1

// --- MetricGlossaryTests ---
let glossaryTests = MetricGlossaryTests()
run("glossary.theSevenDailySignalsEachHaveSafeWords") { try glossaryTests.testTheSevenDailySignalsEachHaveSafeWords() }; testCount += 1
run("glossary.aTrendNeedsFourReadingsAndMoreThanThreePercent") { glossaryTests.testATrendNeedsFourReadingsAndMoreThanThreePercent() }; testCount += 1
run("glossary.aWindowIsDaysWhenThereAreDates") { glossaryTests.testAWindowIsDaysWhenThereAreDates() }; testCount += 1
run("glossary.theTwoGroupsAreSplitByCount") { try glossaryTests.testTheTwoGroupsAreSplitByCount() }; testCount += 1
run("glossary.yesterdayIsOnlyTheDayBefore") { glossaryTests.testYesterdayIsOnlyTheDayBefore() }; testCount += 1

// --- GoalPlanningTests ---
let goalplanTests = GoalPlanningTests()
run("goalplan.presetsMapOneToOneOntoGoalTypes") { goalplanTests.testPresetsMapOneToOneOntoGoalTypes() }; testCount += 1
run("goalplan.baselinesStayUnknownUntilThereIsData") { goalplanTests.testBaselinesStayUnknownUntilThereIsData() }; testCount += 1
run("goalplan.sleepDraftAimsForTheNextChoiceAboveTheUsual") { goalplanTests.testSleepDraftAimsForTheNextChoiceAboveTheUsual() }; testCount += 1
run("goalplan.theSavedGoalReadsAsTheTargetThatWasOffered") { goalplanTests.testTheSavedGoalReadsAsTheTargetThatWasOffered() }; testCount += 1
run("goalplan.sessionDraftsStartFromTheUsual") { goalplanTests.testSessionDraftsStartFromTheUsual() }; testCount += 1
run("goalplan.everyDraftIsSafeForAnyInput") { goalplanTests.testEveryDraftIsSafeForAnyInput() }; testCount += 1
run("goalplan.theWeeklyReviewComesOnceAWeek") { goalplanTests.testTheWeeklyReviewComesOnceAWeek() }; testCount += 1

// --- DayStoreTests ---
let storeTests = DayStoreTests()
run("store.todayAsksHowYouFeelOnlyWithoutAScore") { try storeTests.testTodayAsksHowYouFeelOnlyWithoutAScore() }; testCount += 1
run("store.anAnswerGivesTheHeadlineButNeverAScore") { try storeTests.testAnAnswerGivesTheHeadlineButNeverAScore() }; testCount += 1
run("store.aPainDayNeitherAsksNorPromotesTraining") { try storeTests.testAPainDayNeitherAsksNorPromotesTraining() }; testCount += 1
run("store.aFinishedDayAndABedtime") { try storeTests.testAFinishedDayAndABedtime() }; testCount += 1
run("store.anUnusualReadingComesBeforeTheAnswer") { try storeTests.testAnUnusualReadingComesBeforeTheAnswer() }; testCount += 1
run("store.aChangeMadeRightAfterMidnightStillPlansTheNewDay") { try storeTests.testAChangeMadeRightAfterMidnightStillPlansTheNewDay() }; testCount += 1
run("store.workoutsAloneLeaveTheSampleDayInPlace") { try storeTests.testWorkoutsAloneLeaveTheSampleDayInPlace() }; testCount += 1
run("store.insightsCountsAndNamesTheReadingsOutside") { storeTests.testInsightsCountsAndNamesTheReadingsOutside() }; testCount += 1
run("store.numbersReadAsOnAndroid") { storeTests.testNumbersReadAsOnAndroid() }; testCount += 1
run("store.withNoDataAnAnswerGivesAPlanAndALaterSyncKeepsIt") { try storeTests.testWithNoDataAnAnswerGivesAPlanAndALaterSyncKeepsIt() }; testCount += 1
run("store.changingTheAnswerReplansTheDay") { try storeTests.testChangingTheAnswerReplansTheDay() }; testCount += 1
run("store.yesterdaysAnswerNeverPlansToday") { try storeTests.testYesterdaysAnswerNeverPlansToday() }; testCount += 1
run("store.oldFilesAreReplacedByTheAnswerAndAScoreReplacesTheAnswer") { try storeTests.testOldFilesAreReplacedByTheAnswerAndAScoreReplacesTheAnswer() }; testCount += 1
run("store.onceAScorePlannedTheDayTheAnswerNeverComesBack") { try storeTests.testOnceAScorePlannedTheDayTheAnswerNeverComesBack() }; testCount += 1
run("store.aLaterSyncKeepsWhatWasSkipped") { try storeTests.testALaterSyncKeepsWhatWasSkipped() }; testCount += 1
run("store.aPainReportComesBeforeTheAnswer") { try storeTests.testAPainReportComesBeforeTheAnswer() }; testCount += 1
run("store.doneSnoozedAndUndone") { try storeTests.testDoneSnoozedAndUndone() }; testCount += 1
run("store.anAddedStepSurvivesANewPlan") { try storeTests.testAnAddedStepSurvivesANewPlan() }; testCount += 1
run("store.theTwoImportDatesStayApartAndEarlierDaysStay") { try storeTests.testTheTwoImportDatesStayApartAndEarlierDaysStay() }; testCount += 1
run("store.anImportTakesThePlaceOfTheSampleAndTheSampleIsNeverExported") { try storeTests.testAnImportTakesThePlaceOfTheSampleAndTheSampleIsNeverExported() }; testCount += 1
run("store.aFailedWriteChangesNothing") { try storeTests.testAFailedWriteChangesNothing() }; testCount += 1
run("store.aDamagedFileIsNeverTakenForAnEmptyOne") { try storeTests.testADamagedFileIsNeverTakenForAnEmptyOne() }; testCount += 1
run("store.deleteEverythingLeavesNoFileAndNoAnswer") { try storeTests.testDeleteEverythingLeavesNoFileAndNoAnswer() }; testCount += 1
run("store.theExportKeepsAPersonsOwnWordsInOneCell") { try storeTests.testTheExportKeepsAPersonsOwnWordsInOneCell() }; testCount += 1
run("store.oneGoalAtATime") { try storeTests.testOneGoalAtATime() }; testCount += 1
run("store.aSessionCheckedOffAndLoggedCountsOnce") { try storeTests.testASessionCheckedOffAndLoggedCountsOnce() }; testCount += 1
run("store.remindersNameNothingPrivateAndTheEveningOneNeedsAnOpenStep") { try storeTests.testRemindersNameNothingPrivateAndTheEveningOneNeedsAnOpenStep() }; testCount += 1
run("store.aSnoozeThatEndsInQuietHoursStaysSilent") { try storeTests.testASnoozeThatEndsInQuietHoursStaysSilent() }; testCount += 1

print("\n\(testCount) tests, \(shimAssertionCount) assertions, \(shimFailureCount) failures")
if shimFailureCount > 0 {
    exit(1)
}
print("ALL CHECKS PASSED")
