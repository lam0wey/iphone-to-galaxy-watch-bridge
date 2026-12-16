import SwiftUI

enum BridgeTab: Int, CaseIterable {
    case dashboard
    case health
    case photos
    case control

    var title: String {
        switch self {
        case .dashboard: return "Часы"
        case .health: return "Здоровье"
        case .photos: return "Фото"
        case .control: return "Управление"
        }
    }

    var icon: String {
        switch self {
        case .dashboard: return "applewatch"
        case .health: return "heart.fill"
        case .photos: return "photo.stack"
        case .control: return "slider.horizontal.3"
        }
    }
}

struct ContentView: View {
    @StateObject private var bridge = BluetoothBridgeManager()
    @State private var selectedTab: BridgeTab = .dashboard
    @Namespace private var tabNamespace

    var body: some View {
        ZStack(alignment: .bottom) {
            LiquidGlassBackground(isCharging: bridge.watchIsCharging)

            Group {
                switch selectedTab {
                case .dashboard:
                    DashboardTabView(bridge: bridge)
                case .health:
                    HealthTabView(bridge: bridge)
                case .photos:
                    PhotosTabView(bridge: bridge)
                case .control:
                    ControlTabView(bridge: bridge)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)

            floatingGlassTabBar
                .padding(.horizontal, 18)
                .padding(.bottom, 8)
        }
        .overlay(alignment: .top) {
            if bridge.isFindingIphone {
                Button {
                    bridge.stopFindIphoneAlert()
                } label: {
                    Label("Остановить сигнал поиска iPhone", systemImage: "speaker.slash.fill")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(.white)
                        .padding(.horizontal, 18)
                        .padding(.vertical, 12)
                        .background(Color.red, in: Capsule())
                        .shadow(color: .red.opacity(0.45), radius: 10, y: 4)
                }
                .padding(.top, 12)
            }
        }
    }

    private var floatingGlassTabBar: some View {
        HStack(spacing: 4) {
            ForEach(BridgeTab.allCases, id: \.rawValue) { tab in
                let isSelected = selectedTab == tab
                Button {
                    withAnimation(.spring(response: 0.32, dampingFraction: 0.78)) {
                        selectedTab = tab
                    }
                } label: {
                    VStack(spacing: 3) {
                        Image(systemName: tab.icon)
                            .font(.system(size: 18, weight: isSelected ? .semibold : .regular))
                        Text(tab.title)
                            .font(.system(size: 10, weight: isSelected ? .semibold : .medium))
                    }
                    .foregroundStyle(isSelected ? .primary : .secondary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .background {
                        if isSelected {
                            Capsule()
                                .fill(Color.white.opacity(0.14))
                                .overlay {
                                    Capsule()
                                        .strokeBorder(GeminiPalette.gradient.opacity(0.55), lineWidth: 1)
                                }
                                .matchedGeometryEffect(id: "ACTIVE_TAB_GLASS", in: tabNamespace)
                        }
                    }
                }
                .buttonStyle(.plain)
            }
        }
        .padding(6)
        .background(.thinMaterial, in: Capsule())
        .overlay {
            Capsule()
                .strokeBorder(Color.white.opacity(0.18), lineWidth: 0.75)
        }
        .shadow(color: Color.black.opacity(0.18), radius: 16, x: 0, y: 8)
    }
}

#Preview {
    ContentView()
}
