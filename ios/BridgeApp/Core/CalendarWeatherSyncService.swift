import CoreLocation
import EventKit
import Foundation

struct CalendarEventSyncItem: Codable {
    let title: String
    let startMs: Int64
    let isAllDay: Bool
}

struct WeatherSyncPayload: Codable {
    let tempC: Double
    let minC: Double
    let maxC: Double
    let conditionCode: Int
    let updatedAtMs: Int64
}

final class CalendarWeatherSyncService: NSObject, CLLocationManagerDelegate {
    private let eventStore = EKEventStore()
    private let locationManager = CLLocationManager()
    private var weatherCompletions: [(WeatherSyncPayload?) -> Void] = []

    override init() {
        super.init()
        locationManager.delegate = self
    }

    func fetchUpcomingEvents(completion: @escaping ([CalendarEventSyncItem]) -> Void) {
        let handler: (Bool, Error?) -> Void = { [weak self] granted, _ in
            guard granted, let self else {
                DispatchQueue.main.async { completion([]) }
                return
            }
            let start = Date()
            let end = Calendar.current.date(byAdding: .day, value: 2, to: start) ?? start.addingTimeInterval(172800)
            let pred = self.eventStore.predicateForEvents(withStart: start, end: end, calendars: nil)
            let events = self.eventStore.events(matching: pred)
                .prefix(8)
                .map {
                    CalendarEventSyncItem(
                        title: $0.title ?? "Событие",
                        startMs: Int64($0.startDate.timeIntervalSince1970 * 1000),
                        isAllDay: $0.isAllDay
                    )
                }
            DispatchQueue.main.async { completion(events) }
        }
        if #available(iOS 17.0, *) {
            eventStore.requestFullAccessToEvents(completion: handler)
        } else {
            eventStore.requestAccess(to: .event, completion: handler)
        }
    }

    func fetchWeather(completion: @escaping (WeatherSyncPayload?) -> Void) {
        weatherCompletions.append(completion)
        if weatherCompletions.count > 1 { return }
        let status = locationManager.authorizationStatus
        if status == .notDetermined {
            locationManager.requestWhenInUseAuthorization()
            return
        }
        if status == .authorizedWhenInUse || status == .authorizedAlways {
            locationManager.requestLocation()
        } else {
            // Fallback coordinates (Moscow) if location denied
            queryOpenMeteo(lat: 55.7558, lon: 37.6173)
        }
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        guard !weatherCompletions.isEmpty else { return }
        let status = manager.authorizationStatus
        if status == .authorizedWhenInUse || status == .authorizedAlways {
            manager.requestLocation()
        } else if status == .denied || status == .restricted {
            queryOpenMeteo(lat: 55.7558, lon: 37.6173)
        }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard !weatherCompletions.isEmpty, let loc = locations.last else { return }
        queryOpenMeteo(lat: loc.coordinate.latitude, lon: loc.coordinate.longitude)
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        guard !weatherCompletions.isEmpty else { return }
        queryOpenMeteo(lat: 55.7558, lon: 37.6173)
    }

    private func finishWeather(_ payload: WeatherSyncPayload?) {
        DispatchQueue.main.async {
            let callbacks = self.weatherCompletions
            self.weatherCompletions.removeAll()
            callbacks.forEach { $0(payload) }
        }
    }

    private func queryOpenMeteo(lat: Double, lon: Double) {
        guard let url = URL(string: "https://api.open-meteo.com/v1/forecast?latitude=\(lat)&longitude=\(lon)&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1") else {
            finishWeather(nil)
            return
        }
        URLSession.shared.dataTask(with: url) { data, _, _ in
            guard let data,
                  let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let current = obj["current"] as? [String: Any],
                  let temp = current["temperature_2m"] as? Double,
                  let code = current["weather_code"] as? Int,
                  let daily = obj["daily"] as? [String: Any],
                  let maxArr = daily["temperature_2m_max"] as? [Double],
                  let minArr = daily["temperature_2m_min"] as? [Double] else {
                self.finishWeather(nil)
                return
            }
            let payload = WeatherSyncPayload(
                tempC: temp,
                minC: minArr.first ?? temp,
                maxC: maxArr.first ?? temp,
                conditionCode: code,
                updatedAtMs: Int64(Date().timeIntervalSince1970 * 1000)
            )
            self.finishWeather(payload)
        }.resume()
    }
}
