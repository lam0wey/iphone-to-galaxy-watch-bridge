import SwiftUI

enum GeminiPalette {
    static let blue = Color(red: 0.26, green: 0.52, blue: 0.96)
    static let violet = Color(red: 0.56, green: 0.46, blue: 1.00)
    static let sky = Color(red: 0.36, green: 0.78, blue: 1.00)

    static let gradient = LinearGradient(
        colors: [blue, violet, sky],
        startPoint: .topLeading,
        endPoint: .bottomTrailing
    )
}

struct LiquidGlassBackground: View {
    var isCharging: Bool = false
    @Environment(\.colorScheme) private var colorScheme
    @State private var drift = false

    var body: some View {
        ZStack(alignment: .top) {
            (colorScheme == .dark ? Color(red: 0.047, green: 0.051, blue: 0.063) : Color(red: 0.97, green: 0.975, blue: 0.985))
                .ignoresSafeArea()

            // Subtle Gemini-style aurora horizon glow at the top edge
            Ellipse()
                .fill(
                    LinearGradient(
                        colors: isCharging
                            ? [Color.green.opacity(0.6), Color.mint.opacity(0.5), GeminiPalette.sky.opacity(0.4)]
                            : [GeminiPalette.blue, GeminiPalette.violet, GeminiPalette.sky],
                        startPoint: drift ? .leading : .topLeading,
                        endPoint: drift ? .trailing : .bottomTrailing
                    )
                )
                .frame(width: 420, height: 180)
                .opacity(colorScheme == .dark ? 0.14 : 0.09)
                .blur(radius: 75)
                .offset(x: drift ? 28 : -28, y: -70)
                .ignoresSafeArea()
        }
        .onAppear {
            withAnimation(.easeInOut(duration: 14).repeatForever(autoreverses: true)) {
                drift = true
            }
        }
    }
}

struct LiquidGlassCard: ViewModifier {
    var cornerRadius: CGFloat = 24
    var tint: Color = .clear
    var geminiGlow: Bool = false
    @Environment(\.colorScheme) private var colorScheme

    func body(content: Content) -> some View {
        content
            .background {
                ZStack {
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .fill(.thinMaterial)
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .fill(
                            colorScheme == .dark
                                ? Color(red: 0.09, green: 0.094, blue: 0.11).opacity(0.55)
                                : Color.white.opacity(0.65)
                        )
                    if tint != .clear {
                        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                            .fill(tint.opacity(0.16))
                    }
                }
            }
            .overlay {
                if geminiGlow {
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .strokeBorder(GeminiPalette.gradient.opacity(0.45), lineWidth: 1)
                } else {
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .strokeBorder(
                            LinearGradient(
                                colors: [
                                    Color.white.opacity(colorScheme == .dark ? 0.16 : 0.65),
                                    Color.white.opacity(colorScheme == .dark ? 0.05 : 0.25)
                                ],
                                startPoint: .topLeading,
                                endPoint: .bottomTrailing
                            ),
                            lineWidth: 0.75
                        )
                }
            }
            .shadow(
                color: geminiGlow
                    ? GeminiPalette.blue.opacity(0.12)
                    : Color.black.opacity(colorScheme == .dark ? 0.18 : 0.06),
                radius: geminiGlow ? 10 : 12,
                x: 0,
                y: 6
            )
    }
}

extension View {
    func liquidGlass(cornerRadius: CGFloat = 24, tint: Color = .clear, geminiGlow: Bool = false) -> some View {
        modifier(LiquidGlassCard(cornerRadius: cornerRadius, tint: tint, geminiGlow: geminiGlow))
    }
}

struct StatusPill: View {
    let text: String
    let color: Color

    var body: some View {
        HStack(spacing: 6) {
            Circle()
                .fill(color)
                .frame(width: 7, height: 7)
            Text(text)
                .font(.caption.weight(.semibold))
                .foregroundStyle(.primary)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 5)
        .background(.thinMaterial, in: Capsule())
        .overlay {
            Capsule()
                .strokeBorder(Color.white.opacity(0.16), lineWidth: 0.75)
        }
    }
}

struct MetricRingView: View {
    let progress: Double
    let color: Color
    let lineWidth: CGFloat

    var body: some View {
        ZStack {
            Circle()
                .stroke(color.opacity(0.16), lineWidth: lineWidth)
            Circle()
                .trim(from: 0, to: min(max(progress, 0), 1))
                .stroke(
                    color,
                    style: StrokeStyle(lineWidth: lineWidth, lineCap: .round)
                )
                .rotationEffect(.degrees(-90))
                .animation(.easeOut(duration: 0.45), value: progress)
        }
    }
}

struct QuickActionTile: View {
    let title: String
    let subtitle: String
    let systemImage: String
    let tint: Color
    var isActive: Bool = false
    var isDisabled: Bool = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Image(systemName: systemImage)
                        .font(.title3.weight(.semibold))
                        .foregroundStyle(isActive ? .white : tint)
                        .frame(width: 36, height: 36)
                        .background(
                            (isActive ? Color.white.opacity(0.22) : tint.opacity(0.14)),
                            in: RoundedRectangle(cornerRadius: 12, style: .continuous)
                        )
                    Spacer()
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(isActive ? .white : .primary)
                        .lineLimit(1)
                    Text(subtitle)
                        .font(.caption2)
                        .foregroundStyle(isActive ? .white.opacity(0.85) : .secondary)
                        .lineLimit(1)
                }
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .liquidGlass(cornerRadius: 20, tint: isActive ? tint : .clear)
        }
        .buttonStyle(.plain)
        .disabled(isDisabled)
        .opacity(isDisabled ? 0.5 : 1.0)
    }
}
