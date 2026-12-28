import XCTest
@testable import SpartanKit

/// The day's rules end to end, on made-up readings in a folder that is deleted afterwards. The first
/// seven mirror Android's DayFeelTest.
final class DayStoreTests: XCTestCase {

    private final class Clock { var now = Date(timeIntervalSince1970: 1_790_000_000) }
    private let clock = Clock()
    private var day: Int { localEpochDay(clock.now) }

    private func open(_ files: SpartanFiles) throws -> SpartanStore { try SpartanStore(files: files, now: { [clock] in clock.now }) }

    private func withStore(_ body: (SpartanStore, SpartanFiles) throws -> Void) throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent("spartan-test-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: folder) }
        let files = SpartanFiles(directory: folder)
        try body(open(files), files)
    }

    private func scores(_ scores: [Int: Int]) -> WhoopCsvReader.Staged {
        let cycles = scores.sorted { $0.key < $1.key }.map { day, score in
            WhoopCycleRecord(
                dateEpochDay: day, recoveryScore: score, hrvMs: nil, restingHeartRate: nil, sleepPerformance: nil, sleepDurationHours: nil,
                sleepDebtHours: nil, respiratoryRate: nil, dayStrain: nil, energyKcal: nil, bedMinuteOfDay: nil, wakeMinuteOfDay: nil,
                journalCaffeine: nil, journalAlcohol: nil, journalLateMeal: nil, importedAtMillis: 1_000
            )
        }
        return .init(data: WhoopImportData(cycles: cycles, workouts: []), recognizedFiles: ["cycles.csv"], skippedFiles: [])
    }

    private func breaths(_ days: ClosedRange<Int>, _ rate: Double) -> WhoopCsvReader.Staged {
        let cycles = days.map { day in
            WhoopCycleRecord(
                dateEpochDay: day, recoveryScore: nil, hrvMs: nil, restingHeartRate: nil, sleepPerformance: nil, sleepDurationHours: nil,
                sleepDebtHours: nil, respiratoryRate: rate, dayStrain: nil, energyKcal: nil, bedMinuteOfDay: nil, wakeMinuteOfDay: nil,
                journalCaffeine: nil, journalAlcohol: nil, journalLateMeal: nil, importedAtMillis: 1_000
            )
        }
        return .init(data: WhoopImportData(cycles: cycles, workouts: []), recognizedFiles: ["cycles.csv"], skippedFiles: [])
    }

    private func felt(_ store: SpartanStore) -> [DailyActivity] { store.today.activities.filter { $0.ruleId == RuleIds.feelCheckIn } }
    private func has(_ store: SpartanStore, _ rule: String) -> Bool { store.today.activities.contains { $0.ruleId == rule } }
    private func isPending(_ store: SpartanStore) -> Bool {
        if case .pending = store.today.verdict { return true }
        return false
    }

    // MARK: - How do you feel today?

    func testWithNoDataAnAnswerGivesAPlanAndALaterSyncKeepsIt() throws {
        try withStore { store, files in
            XCTAssertTrue(store.today.activities.isEmpty)
            try store.answer(.good)
            XCTAssertEqual(store.today.feel, .good)
            XCTAssertEqual(felt(store).map { $0.title }, ["Steady cardio"])
            XCTAssertTrue(isPending(store), "no reading is invented")

            try store.complete(felt(store)[0].id)
            try store.sync()
            XCTAssertEqual(store.today.feel, .good)
            XCTAssertEqual(felt(store).map { $0.status }, [.done])
            let reopened = try open(files)
            XCTAssertEqual(reopened.today, store.today, "a restart shows the same day")
        }
    }

    func testChangingTheAnswerReplansTheDay() throws {
        try withStore { store, _ in
            try store.answer(.good)
            try store.answer(.wornOut)
            XCTAssertEqual(Set(felt(store).map { $0.title }), ["Loosen hips and shoulders", "Take an easy walk"])
        }
    }

    func testYesterdaysAnswerNeverPlansToday() throws {
        try withStore { store, _ in
            try store.answer(.good)
            clock.now += 86_400
            try store.sync()
            XCTAssertNil(store.today.feel)
            XCTAssertTrue(store.today.activities.isEmpty)
        }
    }

    func testOldFilesAreReplacedByTheAnswerAndAScoreReplacesTheAnswer() throws {
        try withStore { store, _ in
            _ = try store.add(scores([day - 2: 90]))
            XCTAssertTrue(has(store, RuleIds.staleDataFallback))
            try store.answer(.tired)
            XCTAssertFalse(has(store, RuleIds.staleDataFallback))
            XCTAssertEqual(store.today.verdict, .pending(reason: .stale, lastCycleEpochDay: day - 2))

            _ = try store.add(scores([day: 55]))
            XCTAssertNil(store.today.feel)
            XCTAssertTrue(felt(store).isEmpty)
            XCTAssertTrue(has(store, RuleIds.goodRecoveryGreenlight))
        }
    }

    func testOnceAScorePlannedTheDayTheAnswerNeverComesBack() throws {
        try withStore { store, _ in
            try store.answer(.wornOut)
            _ = try store.add(scores([day: 55]))
            try store.removeImport()
            XCTAssertNil(store.today.feel)
            XCTAssertTrue(felt(store).isEmpty)
        }
    }

    func testALaterSyncKeepsWhatWasSkipped() throws {
        try withStore { store, _ in
            _ = try store.add(scores([day - 2: 90]))
            try store.answer(.good)
            try store.skip(felt(store)[0].id)
            try store.sync()
            XCTAssertEqual(felt(store).map { $0.status }, [.skipped])
        }
    }

    func testAPainReportComesBeforeTheAnswer() throws {
        try withStore { store, _ in
            try store.answer(.good)
            try store.log(felt(store)[0], minutes: 20, effort: 5, pain: true)
            XCTAssertTrue(has(store, RuleIds.painDeload))
            XCTAssertTrue(felt(store).isEmpty)
            XCTAssertNil(store.today.feel)
        }
    }

    func testAnUnusualReadingComesBeforeTheAnswer() throws {
        try withStore { store, _ in
            _ = try store.add(breaths(day - 8 ... day - 2, 14))
            try store.answer(.good)
            _ = try store.add(breaths(day...day, 18))
            XCTAssertTrue(has(store, RuleIds.clinicianReferral))
            XCTAssertTrue(felt(store).isEmpty)
            XCTAssertNil(store.today.feel)
        }
    }

    func testAChangeMadeRightAfterMidnightStillPlansTheNewDay() throws {
        try withStore { store, _ in
            try store.useSample(true)
            let step = store.today.activities[0]
            clock.now += 86_400
            try store.complete(step.id)
            XCTAssertEqual(store.today.day, day)
            XCTAssertFalse(store.today.activities.isEmpty)
        }
    }

    func testWorkoutsAloneLeaveTheSampleDayInPlace() throws {
        try withStore { store, _ in
            try store.useSample(true)
            let before = store.today.activities
            let workout = WhoopWorkoutRecord(
                id: "w", dateEpochDay: day, startMinuteOfDay: 600, durationMinutes: 30, activityName: "Running", strain: nil, energyKcal: nil,
                maxHr: nil, averageHr: nil, hrZone1Pct: nil, hrZone2Pct: nil, hrZone3Pct: nil, hrZone4Pct: nil, hrZone5Pct: nil, importedAtMillis: 1_000
            )
            _ = try store.add(.init(data: WhoopImportData(cycles: [], workouts: [workout]), recognizedFiles: ["workouts.csv"], skippedFiles: []))
            XCTAssertTrue(store.usesSample)
            XCTAssertEqual(store.today.activities, before)
            XCTAssertTrue(store.hasImport, "the page must offer to remove them")
            try store.removeImport()
            XCTAssertFalse(store.hasImport)
        }
    }

    // MARK: - Steps

    func testDoneSnoozedAndUndone() throws {
        try withStore { store, _ in
            try store.finishWelcome(sample: true)
            let step = store.today.activities[0]
            try store.complete(step.id)
            XCTAssertEqual(store.activeDays, [false, false, false, false, false, false, true])
            try store.restore(step)
            XCTAssertEqual(store.today.activities[0], step)

            try store.snooze(step.id)
            clock.now += 59 * 60
            try store.sync()
            XCTAssertEqual(store.today.activities[0].status, .snoozed)
            clock.now += 60
            try store.sync()
            XCTAssertEqual(store.today.activities[0], step)
        }
    }

    func testAnAddedStepSurvivesANewPlan() throws {
        try withStore { store, _ in
            try store.finishWelcome(sample: true)
            guard let action = ActionPlaybook.forMetric(.hrvRmssd).first(where: { !ActionPlaybook.isPlanned($0, today: store.today.activities) }) else {
                return XCTAssertTrue(false, "nothing left to add")
            }
            let id = try store.add(action, metric: .hrvRmssd)
            XCTAssertNotNil(id)
            let again = try store.add(action, metric: .hrvRmssd)
            XCTAssertNil(again)
            _ = try store.add(scores([day: 55]))
            XCTAssertTrue(store.today.activities.contains { $0.id == id })
        }
    }

    // MARK: - Files

    func testTheTwoImportDatesStayApartAndEarlierDaysStay() throws {
        try withStore { store, files in
            _ = try store.add(scores([day - 9: 40, day - 8: 50]))
            let summary = try store.add(scores([day - 8: 60, day - 3: 70]))
            XCTAssertEqual(summary.days, 2)
            XCTAssertEqual(store.importInfo, ImportInfo(importedAtMillis: 1_000, lastDay: day - 3, days: 3))
            let reopened = try open(files)
            XCTAssertEqual(reopened.importInfo, store.importInfo)
        }
    }

    func testAnImportTakesThePlaceOfTheSampleAndTheSampleIsNeverExported() throws {
        try withStore { store, _ in
            try store.finishWelcome(sample: true)
            XCTAssertEqual(store.today.source, .sample)
            XCTAssertNil(store.goalBaselines.sleepPerformancePercent, "the sample is nobody's average")
            XCTAssertFalse(store.export().contains("[Metrics]"))
            XCTAssertFalse(store.export().contains("[Daily plans]"))
            _ = try store.add(scores([day: 55]))
            XCTAssertEqual(store.today.source, .imported)
            XCTAssertTrue(store.export().contains("RECOVERY_SCORE,55.0,%"))
            XCTAssertFalse(store.export().contains("Optional("))
            let step = store.today.activities[0]
            XCTAssertTrue(store.export().contains(",\(step.title),\(step.estimatedMinutes),PLANNED"))
            try store.removeImport()
            XCTAssertEqual(store.today.source, ReadingSource.none)
            XCTAssertTrue(store.export().contains("[Reminders]"))
        }
    }

    func testAFailedWriteChangesNothing() throws {
        try withStore { store, files in
            _ = try store.add(scores([day: 55]))
            let before = store.today
            let info = store.importInfo
            // A file where the folder should be makes every write fail.
            try FileManager.default.removeItem(at: files.directory)
            try Data().write(to: files.directory)
            XCTAssertThrowsError(try store.add(scores([day: 90])))
            XCTAssertThrowsError(try store.complete(before.activities[0].id))
            XCTAssertEqual(store.today, before)
            XCTAssertEqual(store.importInfo, info)
        }
    }

    func testADamagedFileIsNeverTakenForAnEmptyOne() throws {
        try withStore { store, files in
            try store.finishWelcome(sample: false)
            let file = files.directory.appendingPathComponent("spartan.json")
            let damaged = Data("not json".utf8)
            try damaged.write(to: file)
            XCTAssertThrowsError(try open(files))
            let left = try Data(contentsOf: file)
            XCTAssertEqual(left, damaged)
        }
    }

    func testDeleteEverythingLeavesNoFileAndNoAnswer() throws {
        try withStore { store, files in
            _ = try store.add(scores([day - 2: 90]))
            try store.answer(.good)
            try store.setReminders(true)
            try store.deleteEverything()
            XCTAssertFalse(FileManager.default.fileExists(atPath: files.directory.path))
            XCTAssertFalse(store.onboarded)
            XCTAssertNil(store.importInfo)
            XCTAssertTrue(store.today.activities.isEmpty)
            XCTAssertTrue(store.reminders.isEmpty)
            try store.sync()
            XCTAssertNil(store.today.feel)
        }
    }

    func testTheExportKeepsAPersonsOwnWordsInOneCell() throws {
        try withStore { store, _ in
            var constraints = PlanConstraints()
            constraints.limitsNote = "Left knee, \"careful\"\nno jumping"
            try store.save(constraints)
            XCTAssertTrue(store.export().contains("\"Left knee, \"\"careful\"\"\nno jumping\""))
        }
    }

    // MARK: - The goal

    func testOneGoalAtATime() throws {
        try withStore { store, _ in
            try store.start(GoalPlanning.draft(.sleepBetter, baselines: store.goalBaselines), constraints: PlanConstraints())
            let first = store.activeGoal
            try store.start(GoalPlanning.draft(.getFitter, baselines: store.goalBaselines), constraints: PlanConstraints())
            XCTAssertEqual(store.activeGoal?.type, .fitness)
            XCTAssertNil(store.pausedGoal)
            XCTAssertFalse(first?.id == store.activeGoal?.id)
            try store.setGoal(store.activeGoal!.id, .paused)
            XCTAssertNil(store.activeGoal)
            XCTAssertEqual(store.pausedGoal?.type, .fitness)
        }
    }

    func testASessionCheckedOffAndLoggedCountsOnce() throws {
        try withStore { store, _ in
            try store.start(GoalPlanning.draft(.getFitter, baselines: store.goalBaselines), constraints: PlanConstraints())
            try store.answer(.good)
            let session = felt(store)[0]
            try store.complete(session.id)
            XCTAssertEqual(store.goalProgress?.sessionsThisWeek, 1)
            try store.log(session, minutes: 20, effort: 5, pain: false)
            XCTAssertEqual(store.goalProgress?.sessionsThisWeek, 1)
        }
    }

    // MARK: - Reminders

    func testRemindersNameNothingPrivateAndTheEveningOneNeedsAnOpenStep() throws {
        try withStore { store, _ in
            var calendar = Calendar(identifier: .gregorian)
            calendar.timeZone = TimeZone.current
            clock.now = calendar.date(bySettingHour: 9, minute: 0, second: 0, of: clock.now)!
            try store.finishWelcome(sample: true)
            XCTAssertTrue(store.reminders.isEmpty, "off until asked for")
            try store.setReminders(true)
            XCTAssertEqual(store.reminders.map { $0.id }, ["morning", "evening"])
            for step in store.today.activities {
                XCTAssertFalse(store.reminders.contains { $0.title.contains(step.title) || $0.body.contains(step.title) })
                try store.complete(step.id)
            }
            XCTAssertEqual(store.reminders.map { $0.id }, ["morning"])
        }
    }

    func testASnoozeThatEndsInQuietHoursStaysSilent() throws {
        try withStore { store, _ in
            clock.now = Calendar.current.date(bySettingHour: 20, minute: 30, second: 0, of: clock.now)!
            try store.finishWelcome(sample: true)
            let id = store.today.activities[0].id
            try store.snooze(id)
            XCTAssertEqual(store.reminders.map { $0.minuteOfDay }, [21 * 60 + 30])
            try store.snooze(id, minutes: 120)
            XCTAssertTrue(store.reminders.isEmpty)
        }
    }

    // MARK: - What Today puts where (FeelQuestionTest and CheckInScreen on Android)

    private func page(_ store: SpartanStore, minute: Int = 9 * 60) -> TodayPage { TodayPage(store.today, goal: store.activeGoal?.type, minuteOfDay: minute) }

    func testTodayAsksHowYouFeelOnlyWithoutAScore() throws {
        try withStore { store, _ in
            XCTAssertTrue(page(store).asksHowYouFeel, "nothing imported")
            _ = try store.add(scores([day - 2: 80]))
            XCTAssertTrue(page(store).asksHowYouFeel, "old files")
            XCTAssertTrue(page(store).needsNewerExport)
            XCTAssertNil(page(store).raised, "the one thing to do is the import")
            XCTAssertEqual(page(store).headline, "No score for today yet")
            XCTAssertEqual(page(store).block, .noScore)
            _ = try store.add(scores([day: 60]))
            XCTAssertFalse(page(store).asksHowYouFeel, "scored")
            XCTAssertEqual(page(store).block, .recovery(.yellow))
        }
    }

    func testAnAnswerGivesTheHeadlineButNeverAScore() throws {
        try withStore { store, _ in
            _ = try store.add(scores([day - 2: 80]))
            try store.answer(.tired)
            XCTAssertEqual(page(store).headline, "Go easier today")
            XCTAssertFalse(page(store).needsNewerExport)
            XCTAssertEqual(page(store).block, .noScore)
            XCTAssertNotNil(page(store).raised)
            XCTAssertNil(page(store).reason)
        }
    }

    func testAPainDayNeitherAsksNorPromotesTraining() throws {
        try withStore { store, _ in
            _ = try store.add(scores([day: 90]))
            try store.log(store.today.activities[0], minutes: 10, effort: 3, pain: true)
            let page = self.page(store)
            XCTAssertFalse(page.asksHowYouFeel)
            XCTAssertEqual(page.block, .neutral)
            XCTAssertEqual(page.headline, "Make room for rest")
            XCTAssertEqual(page.adjustedNote, "You reported pain, so hard training is set aside.")
            XCTAssertEqual(page.raised?.ruleId, RuleIds.painDeload)
        }
    }

    func testAFinishedDayAndABedtime() throws {
        try withStore { store, _ in
            try store.finishWelcome(sample: true)
            XCTAssertTrue(page(store, minute: 23 * 60 + 50).bedtimeIsNext)
            XCTAssertNil(page(store, minute: 23 * 60 + 50).raised)
            for step in store.today.activities { try store.complete(step.id) }
            XCTAssertTrue(page(store).finished)
            XCTAssertEqual(page(store).headline, "Done for today")
        }
    }

    // MARK: - Words

    func testInsightsCountsAndNamesTheReadingsOutside() {
        func signal(_ metric: MetricType, _ position: SignalPosition, _ day: Int) -> Signal {
            Signal(metric: metric, latest: 50, history: [50, 50, 50, 50, 50, 50], normalLow: 40, normalHigh: 60, position: position, dates: Array((day - 5)...day))
        }
        let words = Words.insights([signal(.recoveryScore, .below, 100), signal(.hrvRmssd, .below, 100), signal(.restingHeartRate, .above, 100), signal(.dayStrain, .above, 99)], today: 100)
        XCTAssertEqual(words.headline, "4 readings are outside your usual")
        XCTAssertEqual(words.line, "Recovery and HRV are lower. Resting heart rate is higher. Yesterday's strain was higher.")
        XCTAssertEqual(Words.insights([signal(.hrvRmssd, .within, 100)], today: 100).headline, "Today looks like your usual")
        XCTAssertEqual(Words.insights([signal(.hrvRmssd, .below, 99)], today: 100).headline, "Your last readings are from yesterday")
        XCTAssertEqual(Words.insights([signal(.hrvRmssd, .below, 99)], today: 100).line, "HRV was lower.")
        XCTAssertEqual(Words.insights([], today: 100).line, "Spartan needs 5 earlier days to compare. You have none yet.")
    }

    func testNumbersReadAsOnAndroid() {
        XCTAssertEqual(Words.value(57.6, .hrvRmssd), "58 ms")
        XCTAssertEqual(Words.value(42, .recoveryScore), "42%")
        XCTAssertEqual(Words.value(1.8, .sleepDebt), "1h 48m")
        XCTAssertEqual(Words.value(14.25, .dayStrain), "14.3")
        XCTAssertEqual(Words.value(12.95, .dayStrain), "13")
        XCTAssertEqual(Words.value(15, .respiratoryRate), "15 rpm")
    }
}
