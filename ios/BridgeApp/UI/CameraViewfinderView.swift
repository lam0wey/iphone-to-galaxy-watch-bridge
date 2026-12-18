import AVFoundation
import Photos
import SwiftUI
import UIKit

final class CameraViewfinderController: NSObject, ObservableObject, AVCaptureVideoDataOutputSampleBufferDelegate, AVCapturePhotoCaptureDelegate {
    let session = AVCaptureSession()
    private let videoOutput = AVCaptureVideoDataOutput()
    private let photoOutput = AVCapturePhotoOutput()
    private let sessionQueue = DispatchQueue(label: "com.bridge.camera.session")
    private var currentPosition: AVCaptureDevice.Position = .back
    private var lastFrameSentAt: Date = .distantPast
    private let ciContext = CIContext()

    weak var bridge: BluetoothBridgeManager?
    @Published var countdown: Int = 0
    @Published var statusText: String = "Трансляция на Galaxy Watch 7"

    func start(bridge: BluetoothBridgeManager) {
        self.bridge = bridge
        sessionQueue.async {
            self.configureSession()
            if !self.session.isRunning {
                self.session.startRunning()
            }
        }
    }

    func stop() {
        sessionQueue.async {
            if self.session.isRunning {
                self.session.stopRunning()
            }
        }
    }

    func flipCamera() {
        sessionQueue.async {
            self.currentPosition = (self.currentPosition == .back) ? .front : .back
            self.session.beginConfiguration()
            for input in self.session.inputs {
                self.session.removeInput(input)
            }
            if let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: self.currentPosition),
               let input = try? AVCaptureDeviceInput(device: device),
               self.session.canAddInput(input) {
                self.session.addInput(input)
            }
            self.session.commitConfiguration()
        }
    }

    func capturePhoto() {
        sessionQueue.async {
            let settings = AVCapturePhotoSettings()
            self.photoOutput.capturePhoto(with: settings, delegate: self)
        }
    }

    func triggerTimer3() {
        guard countdown == 0 else { return }
        countdown = 3
        Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { [weak self] timer in
            guard let self else { timer.invalidate(); return }
            if self.countdown > 1 {
                self.countdown -= 1
            } else {
                self.countdown = 0
                timer.invalidate()
                self.capturePhoto()
            }
        }
    }

    private func configureSession() {
        guard session.inputs.isEmpty else { return }
        session.beginConfiguration()
        session.sessionPreset = .cif352x288
        if let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: currentPosition),
           let input = try? AVCaptureDeviceInput(device: device),
           session.canAddInput(input) {
            session.addInput(input)
        }
        videoOutput.setSampleBufferDelegate(self, queue: sessionQueue)
        videoOutput.alwaysDiscardsLateVideoFrames = true
        if session.canAddOutput(videoOutput) {
            session.addOutput(videoOutput)
        }
        if session.canAddOutput(photoOutput) {
            session.addOutput(photoOutput)
        }
        session.commitConfiguration()
    }

    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        let now = Date()
        guard now.timeIntervalSince(lastFrameSentAt) >= 0.25 else { return }
        lastFrameSentAt = now
        guard let pixelBuffer = CMSampleBufferGetImageBuffer(sampleBuffer) else { return }
        let ciImage = CIImage(cvPixelBuffer: pixelBuffer).oriented(.right)
        guard let cgImage = ciContext.createCGImage(ciImage, from: ciImage.extent) else { return }
        let uiImage = UIImage(cgImage: cgImage)
        guard let jpeg = uiImage.jpegData(compressionQuality: 0.35) else { return }
        bridge?.sendCameraPreviewFrame(jpeg)
    }

    func photoOutput(_ output: AVCapturePhotoOutput, didFinishProcessingPhoto photo: AVCapturePhoto, error: Error?) {
        guard error == nil, let data = photo.fileDataRepresentation(), let image = UIImage(data: data) else { return }
        PHPhotoLibrary.shared().performChanges {
            PHAssetChangeRequest.creationRequestForAsset(from: image)
        } completionHandler: { ok, _ in
            DispatchQueue.main.async {
                self.statusText = ok ? "Фото сохранено в Фото" : "Ошибка сохранения"
            }
        }
    }
}

private struct CameraPreviewLayerView: UIViewRepresentable {
    let session: AVCaptureSession

    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        let layer = AVCaptureVideoPreviewLayer(session: session)
        layer.videoGravity = .resizeAspectFill
        layer.frame = UIScreen.main.bounds
        view.layer.addSublayer(layer)
        return view
    }

    func updateUIView(_ uiView: UIView, context: Context) {
        if let layer = uiView.layer.sublayers?.first as? AVCaptureVideoPreviewLayer {
            layer.frame = uiView.bounds
        }
    }
}

struct CameraViewfinderView: View {
    @ObservedObject var bridge: BluetoothBridgeManager
    @Environment(\.dismiss) private var dismiss
    @StateObject private var controller = CameraViewfinderController()

    var body: some View {
        NavigationStack {
            ZStack {
                CameraPreviewLayerView(session: controller.session)
                    .ignoresSafeArea()

                VStack {
                    Text(controller.statusText)
                        .font(.caption.weight(.semibold))
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(.ultraThinMaterial, in: Capsule())
                        .padding(.top, 12)

                    Spacer()

                    if controller.countdown > 0 {
                        Text("\(controller.countdown)")
                            .font(.system(size: 72, weight: .bold, design: .rounded))
                            .foregroundStyle(.white)
                    }

                    Spacer()

                    HStack(spacing: 36) {
                        Button { controller.triggerTimer3() } label: {
                            Image(systemName: "timer")
                                .font(.title2)
                                .foregroundStyle(.white)
                                .padding(14)
                                .background(.ultraThinMaterial, in: Circle())
                        }
                        Button { controller.capturePhoto() } label: {
                            Circle()
                                .fill(.white)
                                .frame(width: 68, height: 68)
                                .overlay { Circle().stroke(.black.opacity(0.25), lineWidth: 2).padding(4) }
                        }
                        Button { controller.flipCamera() } label: {
                            Image(systemName: "camera.rotate")
                                .font(.title2)
                                .foregroundStyle(.white)
                                .padding(14)
                                .background(.ultraThinMaterial, in: Circle())
                        }
                    }
                    .padding(.bottom, 28)
                }
            }
            .navigationTitle("Видоискатель")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button("Закрыть") { dismiss() }
                }
            }
            .onAppear {
                controller.start(bridge: bridge)
                bridge.onCameraControlCommand = { action in
                    switch action {
                    case "shutter": controller.capturePhoto()
                    case "timer3": controller.triggerTimer3()
                    case "flip": controller.flipCamera()
                    case "close": dismiss()
                    default: break
                    }
                }
            }
            .onDisappear {
                controller.stop()
                bridge.onCameraControlCommand = nil
            }
        }
    }
}
