import XCTest
@testable import SpartanKit

/// 1,500 made-up days, compared with what Android wrote for the same days. The digest is that of
/// Android's file. When an Android rule or word changes on purpose, run `Parity/IosParityDump.kt`
/// again, port the change, and put the new digest here.
final class ParityTests: XCTestCase {
    func testEveryPlanAnswerAndGoalMatchesAndroids() {
        XCTAssertEqual("99041bd6295a2491", ParityTable.digest(ParityTable.lines()))
    }
}
