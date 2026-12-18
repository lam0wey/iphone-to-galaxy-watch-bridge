import Foundation

struct DailyRollupRecord: Codable, Identifiable {
    let id: String // yyyy_MM_dd
    let dayStartMs: Int64
    var stepsSum: Double
    var caloriesSum: Double
    var distanceSum: Double
    var sleepMinutes: Int
    var hrAvg: Double
    var hrMin: Double
    var hrMax: Double
    var hrvAvg: Double
    var spo2Avg: Double
    var skinTempAvg: Double
    var workoutCount: Int
    var workoutMinutes: Int
    var workoutCalories: Double
    var hrCount: Int? = nil
    var hrvCount: Int? = nil
    var spo2Count: Int? = nil
    var skinTempCount: Int? = nil
}

struct PeriodRollupRecord: Codable, Identifiable {
    let id: String // yyyy-MM
    var periodStartMs: Int64
    var periodEndMs: Int64
    var daysCount: Int
    var stepsAvg: Double
    var caloriesAvg: Double
    var sleepMinutesAvg: Int
    var hrAvg: Double
    var hrMin: Double
    var hrMax: Double
    var hrvAvg: Double
    var workoutCount: Int
    var workoutMinutes: Int
}

struct HealthRollupArchive: Codable {
    var dailyRollups: [String: DailyRollupRecord] = [:]
    var periodRollups: [String: PeriodRollupRecord] = [:]
}

/// Tiered local history compaction:
/// - 0..30 days: full raw samples & workouts
/// - 31..180 days: daily rollups (avg/min/max/sum)
/// - 181+ days: monthly rollups
enum HealthRollupService {
    private static let dayFormatter: DateFormatter = {
        let df = DateFormatter()
        df.locale = Locale(identifier: "en_US_POSIX")
        df.dateFormat = "yyyy_MM_dd"
        return df
    }()

    private static let monthFormatter: DateFormatter = {
        let df = DateFormatter()
        df.locale = Locale(identifier: "en_US_POSIX")
        df.dateFormat = "yyyy-MM"
        return df
    }()

    static func rollup(
        samples: [IncomingHealthSample],
        workouts: [IncomingWorkoutRecord],
        existingArchive: HealthRollupArchive,
        now: Date = Date()
    ) -> (retainedSamples: [IncomingHealthSample], retainedWorkouts: [IncomingWorkoutRecord], updatedArchive: HealthRollupArchive) {
        let cal = Calendar.current
        let rawCutoffMs = Int64(cal.startOfDay(for: now.addingTimeInterval(-30 * 86400)).timeIntervalSince1970 * 1000)
        let dailyCutoffMs = Int64(cal.startOfDay(for: now.addingTimeInterval(-180 * 86400)).timeIntervalSince1970 * 1000)

        var retainedSamples: [IncomingHealthSample] = []
        var agedSamplesByDay: [String: [IncomingHealthSample]] = [:]
        for s in samples {
            if s.startMs >= rawCutoffMs {
                retainedSamples.append(s)
            } else {
                let key = dayFormatter.string(from: Date(timeIntervalSince1970: Double(s.startMs) / 1000.0))
                agedSamplesByDay[key, default: []].append(s)
            }
        }

        var retainedWorkouts: [IncomingWorkoutRecord] = []
        var agedWorkoutsByDay: [String: [IncomingWorkoutRecord]] = [:]
        for w in workouts {
            if w.startMs >= rawCutoffMs {
                retainedWorkouts.append(w)
            } else {
                let key = dayFormatter.string(from: Date(timeIntervalSince1970: Double(w.startMs) / 1000.0))
                agedWorkoutsByDay[key, default: []].append(w)
            }
        }

        var archive = existingArchive
        let allAgedDays = Set(agedSamplesByDay.keys).union(agedWorkoutsByDay.keys)
        for dayKey in allAgedDays {
            let daySamples = agedSamplesByDay[dayKey] ?? []
            let dayWorkouts = agedWorkoutsByDay[dayKey] ?? []
            let firstMs = daySamples.first?.startMs ?? dayWorkouts.first?.startMs ?? rawCutoffMs
            let dayStart = Calendar.current.startOfDay(for: Date(timeIntervalSince1970: Double(firstMs) / 1000.0))
            let dayStartMs = Int64(dayStart.timeIntervalSince1970 * 1000)

            var steps = 0.0
            var cals = 0.0
            var dist = 0.0
            var sleepMins = 0
            var hrs: [Double] = []
            var hrvs: [Double] = []
            var spo2s: [Double] = []
            var temps: [Double] = []

            for s in daySamples {
                switch s.metric {
                case "steps": steps += s.value
                case "calories": cals += s.value
                case "distance": dist += s.value
                case "sleep": sleepMins += Int(s.value)
                case "heart_rate": if s.value > 0 { hrs.append(s.value) }
                case "hrv": if s.value > 0 { hrvs.append(s.value) }
                case "spo2": if s.value > 0 { spo2s.append(s.value) }
                case "skin_temp": if s.value > 20 { temps.append(s.value) }
                default: break
                }
            }

            let wMins = dayWorkouts.reduce(0) { $0 + max(Int(($1.endMs - $1.startMs) / 60000), 1) }
            let wCals = dayWorkouts.reduce(0.0) { $0 + $1.calories }

            if var prev = archive.dailyRollups[dayKey] {
                prev.stepsSum += steps
                prev.caloriesSum += cals
                prev.distanceSum += dist
                prev.sleepMinutes += sleepMins
                if let mn = hrs.min() { prev.hrMin = prev.hrMin > 0 ? min(prev.hrMin, mn) : mn }
                if let mx = hrs.max() { prev.hrMax = max(prev.hrMax, mx) }
                if !hrs.isEmpty {
                    let oldC = prev.hrCount ?? (prev.hrAvg > 0 ? 1 : 0)
                    let newC = hrs.count
                    prev.hrAvg = (prev.hrAvg * Double(oldC) + hrs.reduce(0, +)) / Double(oldC + newC)
                    prev.hrCount = oldC + newC
                }
                if !hrvs.isEmpty {
                    let oldC = prev.hrvCount ?? (prev.hrvAvg > 0 ? 1 : 0)
                    let newC = hrvs.count
                    prev.hrvAvg = (prev.hrvAvg * Double(oldC) + hrvs.reduce(0, +)) / Double(oldC + newC)
                    prev.hrvCount = oldC + newC
                }
                if !spo2s.isEmpty {
                    let oldC = prev.spo2Count ?? (prev.spo2Avg > 0 ? 1 : 0)
                    let newC = spo2s.count
                    prev.spo2Avg = (prev.spo2Avg * Double(oldC) + spo2s.reduce(0, +)) / Double(oldC + newC)
                    prev.spo2Count = oldC + newC
                }
                if !temps.isEmpty {
                    let oldC = prev.skinTempCount ?? (prev.skinTempAvg > 0 ? 1 : 0)
                    let newC = temps.count
                    prev.skinTempAvg = (prev.skinTempAvg * Double(oldC) + temps.reduce(0, +)) / Double(oldC + newC)
                    prev.skinTempCount = oldC + newC
                }
                prev.workoutCount += dayWorkouts.count
                prev.workoutMinutes += wMins
                prev.workoutCalories += wCals
                archive.dailyRollups[dayKey] = prev
            } else {
                archive.dailyRollups[dayKey] = DailyRollupRecord(
                    id: dayKey,
                    dayStartMs: dayStartMs,
                    stepsSum: steps,
                    caloriesSum: cals,
                    distanceSum: dist,
                    sleepMinutes: sleepMins,
                    hrAvg: hrs.isEmpty ? 0 : hrs.reduce(0, +) / Double(hrs.count),
                    hrMin: hrs.min() ?? 0,
                    hrMax: hrs.max() ?? 0,
                    hrvAvg: hrvs.isEmpty ? 0 : hrvs.reduce(0, +) / Double(hrvs.count),
                    spo2Avg: spo2s.isEmpty ? 0 : spo2s.reduce(0, +) / Double(spo2s.count),
                    skinTempAvg: temps.isEmpty ? 0 : temps.reduce(0, +) / Double(temps.count),
                    workoutCount: dayWorkouts.count,
                    workoutMinutes: wMins,
                    workoutCalories: wCals,
                    hrCount: hrs.count,
                    hrvCount: hrvs.count,
                    spo2Count: spo2s.count,
                    skinTempCount: temps.count
                )
            }
        }

        // Compact 181+ day daily rollups into monthly PeriodRollupRecord
        let oldDailyKeys = archive.dailyRollups.filter { $0.value.dayStartMs < dailyCutoffMs }.map(\.key)
        if !oldDailyKeys.isEmpty {
            var byMonth: [String: [DailyRollupRecord]] = [:]
            for k in oldDailyKeys {
                if let rec = archive.dailyRollups.removeValue(forKey: k) {
                    let mKey = monthFormatter.string(from: Date(timeIntervalSince1970: Double(rec.dayStartMs) / 1000.0))
                    byMonth[mKey, default: []].append(rec)
                }
            }
            for (mKey, recs) in byMonth {
                let hrs = recs.map(\.hrAvg).filter { $0 > 0 }
                let hrvs = recs.map(\.hrvAvg).filter { $0 > 0 }
                let minHr = recs.map(\.hrMin).filter { $0 > 0 }.min() ?? 0
                let maxHr = recs.map(\.hrMax).max() ?? 0
                let pStart = recs.map(\.dayStartMs).min() ?? 0
                let pEnd = recs.map(\.dayStartMs).max() ?? 0
                let batchCount = max(recs.count, 1)
                let batchStepsAvg = recs.reduce(0.0) { $0 + $1.stepsSum } / Double(batchCount)
                let batchCalAvg = recs.reduce(0.0) { $0 + $1.caloriesSum } / Double(batchCount)
                let batchSleepAvg = recs.reduce(0) { $0 + $1.sleepMinutes } / batchCount
                let batchHrAvg = hrs.isEmpty ? 0 : hrs.reduce(0, +) / Double(hrs.count)
                let batchHrvAvg = hrvs.isEmpty ? 0 : hrvs.reduce(0, +) / Double(hrvs.count)
                let batchWCount = recs.reduce(0) { $0 + $1.workoutCount }
                let batchWMins = recs.reduce(0) { $0 + $1.workoutMinutes }

                if var prev = archive.periodRollups[mKey] {
                    let totalDays = max(prev.daysCount + recs.count, 1)
                    prev.periodStartMs = min(prev.periodStartMs, pStart)
                    prev.periodEndMs = max(prev.periodEndMs, pEnd)
                    prev.stepsAvg = (prev.stepsAvg * Double(prev.daysCount) + batchStepsAvg * Double(recs.count)) / Double(totalDays)
                    prev.caloriesAvg = (prev.caloriesAvg * Double(prev.daysCount) + batchCalAvg * Double(recs.count)) / Double(totalDays)
                    prev.sleepMinutesAvg = (prev.sleepMinutesAvg * prev.daysCount + batchSleepAvg * recs.count) / totalDays
                    if batchHrAvg > 0 {
                        prev.hrAvg = prev.hrAvg > 0
                            ? (prev.hrAvg * Double(prev.daysCount) + batchHrAvg * Double(recs.count)) / Double(totalDays)
                            : batchHrAvg
                    }
                    if minHr > 0 { prev.hrMin = prev.hrMin > 0 ? min(prev.hrMin, minHr) : minHr }
                    prev.hrMax = max(prev.hrMax, maxHr)
                    if batchHrvAvg > 0 {
                        prev.hrvAvg = prev.hrvAvg > 0
                            ? (prev.hrvAvg * Double(prev.daysCount) + batchHrvAvg * Double(recs.count)) / Double(totalDays)
                            : batchHrvAvg
                    }
                    prev.daysCount = totalDays
                    prev.workoutCount += batchWCount
                    prev.workoutMinutes += batchWMins
                    archive.periodRollups[mKey] = prev
                } else {
                    archive.periodRollups[mKey] = PeriodRollupRecord(
                        id: mKey,
                        periodStartMs: pStart,
                        periodEndMs: pEnd,
                        daysCount: recs.count,
                        stepsAvg: batchStepsAvg,
                        caloriesAvg: batchCalAvg,
                        sleepMinutesAvg: batchSleepAvg,
                        hrAvg: batchHrAvg,
                        hrMin: minHr,
                        hrMax: maxHr,
                        hrvAvg: batchHrvAvg,
                        workoutCount: batchWCount,
                        workoutMinutes: batchWMins
                    )
                }
            }
        }

        return (retainedSamples, retainedWorkouts, archive)
    }
}
