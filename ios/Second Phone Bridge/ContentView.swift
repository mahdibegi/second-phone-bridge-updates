import SwiftUI
import AVKit
import AVFoundation
import PhotosUI
import UniformTypeIdentifiers

private enum MainTab: Hashable {
    case home, calls, messages, contacts, settings
}

struct ContentView: View {
    @StateObject private var store = BridgeStore()
    @State private var selectedTab: MainTab = .home
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        TabView(selection: $selectedTab) {
            HomeScreen(selectedTab: $selectedTab)
                .tabItem { Label(L10n.text("home", language: store.language), systemImage: "house.fill") }
                .tag(MainTab.home)
            CallsScreen()
                .tabItem { Label(L10n.text("calls", language: store.language), systemImage: "phone.fill") }
                .tag(MainTab.calls)
            MessagesScreen()
                .tabItem { Label(L10n.text("messages", language: store.language), systemImage: "message.fill") }
                .tag(MainTab.messages)
            ContactsScreen()
                .tabItem { Label(L10n.text("contacts", language: store.language), systemImage: "person.crop.circle.fill") }
                .tag(MainTab.contacts)
            SettingsScreen()
                .tabItem { Label(L10n.text("settings", language: store.language), systemImage: "gearshape.fill") }
                .tag(MainTab.settings)
        }
        .tint(Color.accentColor)
        .environmentObject(store)
        .environment(\.layoutDirection, store.language.isRTL ? .rightToLeft : .leftToRight)
        .alert(L10n.text("appName", language: store.language), isPresented: Binding(
            get: { store.lastError != nil },
            set: { if !$0 { store.lastError = nil } }
        )) {
            Button(L10n.text("ok", language: store.language), role: .cancel) { store.lastError = nil }
        } message: {
            Text(store.lastError ?? "")
        }
        .confirmationDialog(L10n.text("audioReport", language: store.language), isPresented: $store.showingCallFeedback, titleVisibility: .visible) {
            Button(L10n.text("audioGood", language: store.language)) { store.reportAudioQuality("good") }
            Button(L10n.text("audioPoor", language: store.language)) { store.reportAudioQuality("problem") }
            Button(L10n.text("cancel", language: store.language), role: .cancel) { }
        }
        .onReceive(NotificationCenter.default.publisher(for: .openBridgeConversation)) { _ in
            selectedTab = .messages
        }
        .overlay(alignment: .top) {
            if let caller = store.pendingIncomingCall {
                IncomingCallCard(name: caller, phone: store.pendingIncomingCallerPhone)
                    .padding(.horizontal, 16)
                    .padding(.top, 8)
                    .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .overlay(alignment: .bottom) {
            if store.isRemoteCallActive && store.isCallAudioLive {
                Button { store.toggleCallSpeaker() } label: {
                    Label(
                        L10n.text(store.isCallSpeakerOn ? "callSpeakerOn" : "callSpeakerOff", language: store.language),
                        systemImage: store.isCallSpeakerOn ? "speaker.wave.2.fill" : "speaker.fill"
                    )
                    .font(.subheadline.weight(.semibold))
                    .padding(.horizontal, 18)
                    .padding(.vertical, 12)
                    .background(Color.accentColor, in: Capsule())
                    .foregroundStyle(.white)
                    .shadow(color: Color.black.opacity(0.15), radius: 8, y: 3)
                }
                .buttonStyle(.plain)
                .padding(.bottom, 10)
                .accessibilityLabel(Text(L10n.text("callSpeakerToggle", language: store.language)))
            }
        }
        .animation(.snappy, value: store.isRemoteCallActive)
        .animation(.snappy, value: store.pendingIncomingCall)
        .onAppear { store.transport.restorePairing() }
        .onChange(of: scenePhase) { phase in
            guard store.isPaired, !store.isDemoMode else { return }
            if phase == .background {
                // The bluetooth-central background mode keeps scanning and the
                // connection alive while the app is suspended.
                store.transport.keepAlive()
            } else if phase == .active {
                // Coming back to the foreground, resume the automatic reconnect
                // immediately instead of waiting for the next advertisement.
                if !store.isConnected { store.reconnectNow() }
            }
        }
    }
}

private struct FilesScreen: View {
    @EnvironmentObject private var store: BridgeStore
    @Environment(\.dismiss) private var dismiss
    @State private var photoItem: PhotosPickerItem?
    @State private var showingDocumentPicker = false
    @State private var loadingPhoto = false

    var body: some View {
        NavigationStack {
            List {
                Section {
                    PhotosPicker(selection: $photoItem, matching: .images) {
                        Label(L10n.text("sendPhoto", language: store.language), systemImage: "photo.on.rectangle")
                    }
                    Button { showingDocumentPicker = true } label: {
                        Label(L10n.text("sendDocument", language: store.language), systemImage: "doc")
                    }
                } footer: {
                    if !store.isConnected && !store.isDemoMode {
                        Text(L10n.text("connectBeforeSendingFile", language: store.language))
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                }

                if store.fileTransfers.isEmpty {
                    Text(L10n.text("noFilesYet", language: store.language))
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .center)
                        .padding(.top, 24)
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                } else {
                    Section(L10n.text("files", language: store.language)) {
                        ForEach(store.fileTransfers) { transfer in
                            FileTransferRow(transfer: transfer)
                                .listRowSeparator(.hidden)
                                .listRowBackground(Color.clear)
                        }
                    }
                }
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
            .background(Color(uiColor: .systemGroupedBackground))
            .navigationTitle(L10n.text("files", language: store.language))
            .navigationBarTitleDisplayMode(.large)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button(L10n.text("cancel", language: store.language)) { dismiss() }
                }
            }
            .fileImporter(isPresented: $showingDocumentPicker, allowedContentTypes: [.item]) { result in
                guard case .success(let url) = result else { return }
                importFile(url)
            }
            .onChange(of: photoItem) { _, item in
                guard let item else { return }
                loadingPhoto = true
                Task {
                    let data = try? await item.loadTransferable(type: Data.self)
                    await MainActor.run {
                        loadingPhoto = false
                        if let data, !data.isEmpty {
                            let type = item.supportedContentTypes.first
                            let mime = type?.preferredMIMEType ?? "image/jpeg"
                            let ext = type?.preferredFilenameExtension ?? "jpg"
                            let name = "photo-\(Int(Date().timeIntervalSince1970)).\(ext)"
                            store.sendFile(name: name, mime: mime, data: data)
                        } else {
                            store.lastError = L10n.text("genericBridgeError", language: store.language)
                        }
                        photoItem = nil
                    }
                }
            }
        }
    }

    private func importFile(_ url: URL) {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        do {
            let data = try Data(contentsOf: url)
            store.sendFile(name: url.lastPathComponent, mime: FileTransferSupport.mimeType(for: url), data: data)
        } catch {
            store.lastError = L10n.text("genericBridgeError", language: store.language)
        }
    }
}

private struct FileTransferRow: View {
    @EnvironmentObject private var store: BridgeStore
    let transfer: FileTransfer

    private var stateText: String {
        switch transfer.state {
        case .waiting: return L10n.text("transferWaiting", language: store.language)
        case .sending: return "\(L10n.text("transferSending", language: store.language)) · \(Int(transfer.progress * 100))%"
        case .sent: return L10n.text("transferSent", language: store.language)
        case .failed: return transfer.errorText ?? L10n.text("transferFailed", language: store.language)
        case .cancelled: return L10n.text("transferCancelled", language: store.language)
        }
    }

    private var stateColor: Color {
        switch transfer.state {
        case .waiting, .sending: return .accentColor
        case .sent: return .green
        case .failed: return .red
        case .cancelled: return .secondary
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 9) {
            HStack(spacing: 12) {
                ZStack {
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                        .fill(stateColor.opacity(0.13))
                        .frame(width: 38, height: 38)
                    Image(systemName: transfer.mime.hasPrefix("image/") ? "photo.fill" : "doc.fill")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(stateColor)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(transfer.name)
                        .font(.subheadline.weight(.semibold))
                        .lineLimit(1)
                    Text(FileTransferSupport.sizeText(transfer.size))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer(minLength: 0)
                if transfer.state == .sending || transfer.state == .waiting {
                    Button {
                        store.cancelFileTransfer(transfer.id)
                    } label: {
                        Image(systemName: "xmark.circle.fill")
                            .font(.title3)
                            .foregroundStyle(.secondary)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(L10n.text("cancelTransfer", language: store.language))
                } else if transfer.state == .failed {
                    Button(L10n.text("transferRetry", language: store.language)) {
                        store.retryFileTransfer(transfer.id)
                    }
                    .font(.caption.weight(.semibold))
                    .buttonStyle(.borderedProminent)
                    .controlSize(.small)
                }
            }
            if transfer.state == .sending {
                ProgressView(value: transfer.progress)
                    .tint(Color.accentColor)
                    .accessibilityValue("\(Int(transfer.progress * 100))%")
            }
            Text(stateText)
                .font(.caption)
                .foregroundStyle(stateColor)
                .fixedSize(horizontal: false, vertical: true)
            if transfer.state == .sent, let savedAs = transfer.savedAs, !savedAs.isEmpty {
                Text("\(L10n.text("savedOnAndroid", language: store.language)) \(savedAs)")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
        }
        .padding(13)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 17, style: .continuous))
        .padding(.vertical, 3)
    }
}

/// Banner shown while the Android phone reports an incoming call, with the caller's synced
/// photo (or coloured initials) and the current notification rule.
private struct IncomingCallCard: View {
    @EnvironmentObject private var store: BridgeStore
    let name: String
    let phone: String?

    var body: some View {
        HStack(spacing: 12) {
            Avatar(name: name, phone: phone, size: 48)
            VStack(alignment: .leading, spacing: 3) {
                Text(name).font(.subheadline.weight(.semibold)).lineLimit(1)
                Text(L10n.text("incomingCall", language: store.language))
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            Spacer(minLength: 0)
            Image(systemName: store.notificationRule(for: phone ?? "").icon)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(store.notificationRule(for: phone ?? "") == .muted ? Color.orange : Color.accentColor)
                .accessibilityHidden(true)
        }
        .padding(14)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(Color.accentColor.opacity(0.25), lineWidth: 1))
        .shadow(color: Color.black.opacity(0.08), radius: 12, y: 5)
        .accessibilityElement(children: .combine)
    }
}

private struct HomeScreen: View {
    @EnvironmentObject private var store: BridgeStore
    @Binding var selectedTab: MainTab
    @State private var showingPairing = false
    @State private var showingSearch = false
    @State private var showingFiles = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 24) {
                    topHeading
                    searchButton
                    connectionCard
                    if store.isDemoMode { DemoNotice() }
                    if store.isPaired || store.isDemoMode {
                        stats
                        recentCalls
                        recentMessages
                    } else {
                        privacyCard
                    }
                }
                .padding(.horizontal, 20)
                .padding(.top, 12)
                .padding(.bottom, 30)
            }
            .background(Color(uiColor: .systemGroupedBackground))
            .toolbar(.hidden, for: .navigationBar)
            .sheet(isPresented: $showingPairing) {
                PairingView()
                    .environmentObject(store)
                    .presentationDetents([.large])
                    .presentationDragIndicator(.visible)
            }
            .sheet(isPresented: $showingSearch) {
                SearchScreen(initialQuery: "")
                    .environmentObject(store)
            }
            .sheet(isPresented: $showingFiles) {
                FilesScreen()
                    .environmentObject(store)
            }
        }
    }

    private var searchButton: some View {
        HStack(spacing: 10) {
            Button { showingSearch = true } label: {
                HStack(spacing: 9) {
                    Image(systemName: "magnifyingglass")
                        .foregroundStyle(.secondary)
                    Text(L10n.text("searchAll", language: store.language))
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                    Spacer(minLength: 0)
                }
                .font(.subheadline)
                .padding(.horizontal, 14)
                .padding(.vertical, 12)
                .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(Color.primary.opacity(0.045), lineWidth: 1))
            }
            .buttonStyle(.plain)
            .accessibilityLabel(L10n.text("searchAll", language: store.language))
            .accessibilityAddTraits(.isButton)
            Button { showingFiles = true } label: {
                Image(systemName: "paperplane")
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(Color.accentColor)
                    .frame(width: 45, height: 45)
                    .background(Color.accentColor.opacity(0.12), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
            .buttonStyle(.plain)
            .accessibilityLabel(L10n.text("sendFile", language: store.language))
        }
    }

    private var topHeading: some View {
        VStack(alignment: .leading, spacing: 9) {
            HStack(spacing: 10) {
                ZStack {
                    RoundedRectangle(cornerRadius: 13, style: .continuous)
                        .fill(Color.accentColor.opacity(0.12))
                        .frame(width: 43, height: 43)
                    Image(systemName: "iphone.gen3.radiowaves.left.and.right")
                        .font(.system(size: 21, weight: .semibold))
                        .foregroundStyle(Color.accentColor)
                }
                Text(L10n.text("appName", language: store.language))
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.secondary)
            }
            Text(L10n.text("greeting", language: store.language))
                .font(.system(.largeTitle, design: .rounded, weight: .bold))
                .lineSpacing(1)
                .fixedSize(horizontal: false, vertical: true)
            Text(L10n.text("heroSubtitle", language: store.language))
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }

    private var cardSubtitle: String {
        if !store.isDemoMode, store.isPaired, !store.isConnected, store.isNearby {
            return L10n.text("nearby", language: store.language)
        }
        if store.statusMessage.isEmpty { return L10n.text("connectSubtitle", language: store.language) }
        return L10n.connectionStatus(store.statusMessage, language: store.language)
    }

    private var connectionCard: some View {
        VStack(alignment: .leading, spacing: 18) {
            HStack(alignment: .top, spacing: 13) {
                ZStack {
                    RoundedRectangle(cornerRadius: 15, style: .continuous)
                        .fill(store.isConnected ? Color.green.opacity(0.13) : Color.accentColor.opacity(0.12))
                        .frame(width: 48, height: 48)
                    Image(systemName: store.isConnected ? "checkmark.icloud.fill" : "iphone.gen3")
                        .font(.system(size: 22, weight: .semibold))
                        .foregroundStyle(store.isConnected ? Color.green : Color.accentColor)
                }
                VStack(alignment: .leading, spacing: 4) {
                    Text(store.isDemoMode ? L10n.text("demo", language: store.language) : (store.isPaired ? L10n.text("paired", language: store.language) : L10n.text("notConnected", language: store.language)))
                        .font(.headline)
                    Text(store.isDemoMode ? L10n.text("demoOnly", language: store.language) : cardSubtitle)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
                Circle()
                    .fill(store.isConnected ? Color.green : (store.isDemoMode ? Color.orange : Color.secondary.opacity(0.35)))
                    .frame(width: 9, height: 9)
                    .padding(.top, 7)
                    .accessibilityLabel(store.isConnected ? L10n.text("paired", language: store.language) : L10n.text("notConnected", language: store.language))
            }

            if !store.isPaired && !store.isDemoMode {
                Button { showingPairing = true } label: {
                    HStack(spacing: 8) {
                        Image(systemName: "qrcode.viewfinder")
                        Text(L10n.text("connectPhone", language: store.language))
                    }
                    .font(.subheadline.weight(.semibold))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 14)
                    .background(Color.accentColor, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                    .foregroundStyle(.white)
                }
                .buttonStyle(.plain)
                Button { store.enterDemoMode() } label: {
                    HStack(spacing: 7) {
                        Image(systemName: "play.circle")
                        Text(L10n.text("trySample", language: store.language))
                    }
                    .font(.subheadline.weight(.medium))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
                    .foregroundStyle(Color.accentColor)
                    .background(Color.accentColor.opacity(0.08), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
                .buttonStyle(.plain)
            } else if store.isDemoMode {
                Button { store.leaveDemoMode() } label: {
                    Text(L10n.text("connectPhone", language: store.language))
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 13)
                        .background(Color.accentColor, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        .foregroundStyle(.white)
                }
                .buttonStyle(.plain)
            } else {
                HStack(spacing: 7) {
                    Image(systemName: "lock.fill")
                    Text(L10n.text("directEncrypted", language: store.language))
                    Spacer()
                    Text(L10n.text("noServer", language: store.language))
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                }
                .font(.caption.weight(.medium))
                .foregroundStyle(.secondary)
                if !store.isConnected {
                    if store.isNearby {
                        Button { store.reconnectNow() } label: {
                            HStack(spacing: 7) {
                                Image(systemName: "arrow.triangle.2.circlepath")
                                Text(L10n.text("reconnectNow", language: store.language))
                            }
                            .font(.subheadline.weight(.semibold))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 13)
                            .background(Color.accentColor, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                            .foregroundStyle(.white)
                        }
                        .buttonStyle(.plain)
                        .accessibilityHint(Text(L10n.text("nearby", language: store.language)))
                    }
                    Text(L10n.text("autoReconnectInfo", language: store.language))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        .padding(18)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 22, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).stroke(Color.primary.opacity(0.045), lineWidth: 1))
        .shadow(color: Color.black.opacity(0.035), radius: 14, y: 6)
    }

    private var stats: some View {
        HStack(spacing: 12) {
            StatTile(value: store.calls.count, title: L10n.text("calls", language: store.language), icon: "phone.arrow.up.right", color: .green)
            StatTile(value: store.conversations.count, title: L10n.text("messages", language: store.language), icon: "bubble.left.and.bubble.right", color: .blue)
            StatTile(value: store.contacts.count, title: L10n.text("contacts", language: store.language), icon: "person.2", color: .orange)
        }
    }

    private var recentCalls: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionHeader(title: L10n.text("recentCalls", language: store.language), action: L10n.text("seeAll", language: store.language)) { selectedTab = .calls }
            ForEach(store.calls.prefix(2)) { call in
                CompactCallRow(call: call)
            }
        }
    }

    private var recentMessages: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionHeader(title: L10n.text("recentMessages", language: store.language), action: L10n.text("seeAll", language: store.language)) { selectedTab = .messages }
            ForEach(store.conversations.prefix(2)) { conversation in
                CompactMessageRow(conversation: conversation) { selectedTab = .messages }
            }
        }
    }

    private var privacyCard: some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: "lock.shield.fill")
                .font(.title3)
                .foregroundStyle(Color.accentColor)
            VStack(alignment: .leading, spacing: 5) {
                Text(L10n.text("directEncrypted", language: store.language)).font(.subheadline.weight(.semibold))
                Text(L10n.text("privacyDetail", language: store.language))
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(16)
        .background(Color.accentColor.opacity(0.07), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
}

private struct StatTile: View {
    let value: Int
    let title: String
    let icon: String
    let color: Color

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Image(systemName: icon)
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(color)
                .frame(width: 31, height: 31)
                .background(color.opacity(0.12), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            Text("\(value)")
                .font(.title2.bold().monospacedDigit())
            Text(title)
                .font(.caption)
                .foregroundStyle(.secondary)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
}

private struct SectionHeader: View {
    let title: String
    var action: String? = nil
    var onAction: (() -> Void)? = nil

    var body: some View {
        HStack {
            Text(title).font(.headline)
            Spacer()
            if let action, let onAction {
                Button(action, action: onAction)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(Color.accentColor)
            }
        }
    }
}

private struct DemoNotice: View {
    @EnvironmentObject private var store: BridgeStore

    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: "play.rectangle.fill")
                .foregroundStyle(.orange)
            VStack(alignment: .leading, spacing: 4) {
                Text(L10n.text("demo", language: store.language)).font(.caption.weight(.bold))
                Text(L10n.text("sampleIntro", language: store.language))
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(Color.orange.opacity(0.1), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

private struct CallsScreen: View {
    @EnvironmentObject private var store: BridgeStore

    var body: some View {
        NavigationStack {
            Group {
                if store.calls.isEmpty {
                    EmptyState(icon: "phone", title: L10n.text("emptyCalls", language: store.language))
                } else {
                    List {
                        if store.isDemoMode { DemoListHeader() }
                        ForEach(store.calls) { call in
                            CallRow(call: call)
                                .listRowSeparator(.hidden)
                                .listRowBackground(Color.clear)
                        }
                    }
                    .listStyle(.plain)
                    .scrollContentBackground(.hidden)
                }
            }
            .background(Color(uiColor: .systemGroupedBackground))
            .navigationTitle(L10n.text("calls", language: store.language))
            .navigationBarTitleDisplayMode(.large)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    NavigationLink {
                        CallLogScreen().environmentObject(store)
                    } label: {
                        Image(systemName: "list.bullet.rectangle")
                    }
                    .accessibilityLabel(L10n.text("callLog", language: store.language))
                }
            }
        }
    }
}

private enum CallLogRange: String, CaseIterable, Identifiable {
    case all, week, month, custom

    var id: String { rawValue }

    var titleKey: String {
        switch self {
        case .all: return "allDates"
        case .week: return "last7Days"
        case .month: return "last30Days"
        case .custom: return "customRange"
        }
    }
}

private struct CallLogScreen: View {
    @EnvironmentObject private var store: BridgeStore
    @State private var searchText = ""
    @State private var range: CallLogRange = .all
    @State private var customFrom = Calendar.current.date(byAdding: .day, value: -7, to: .now) ?? .now
    @State private var customTo = Date()
    @State private var exportURL: URL?

    private var filtered: [PhoneCall] {
        let query = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        let calendar = Calendar.current
        return store.calls.filter { call in
            let matchesQuery = query.isEmpty || call.contactName.localizedCaseInsensitiveContains(query) || call.phone.localizedCaseInsensitiveContains(query)
            guard matchesQuery else { return false }
            switch range {
            case .all:
                return true
            case .week:
                return call.date >= calendar.date(byAdding: .day, value: -7, to: Date()) ?? .distantPast
            case .month:
                return call.date >= calendar.date(byAdding: .day, value: -30, to: Date()) ?? .distantPast
            case .custom:
                let start = calendar.startOfDay(for: customFrom)
                let end = calendar.date(byAdding: .day, value: 1, to: calendar.startOfDay(for: customTo)) ?? Date()
                return call.date >= start && call.date < end
            }
        }
    }

    private func directionText(_ call: PhoneCall) -> String {
        switch call.direction {
        case "missed": return L10n.text("missedCall", language: store.language)
        case "incoming": return L10n.text("incomingCall", language: store.language)
        default: return L10n.text("outgoingCall", language: store.language)
        }
    }

    var body: some View {
        List {
            Section {
                Picker(L10n.text("dateRange", language: store.language), selection: $range) {
                    ForEach(CallLogRange.allCases) { option in
                        Text(L10n.text(option.titleKey, language: store.language)).tag(option)
                    }
                }
                if range == .custom {
                    DatePicker(L10n.text("fromDate", language: store.language), selection: $customFrom, displayedComponents: .date)
                    DatePicker(L10n.text("toDate", language: store.language), selection: $customTo, displayedComponents: .date)
                }
            }

            if filtered.isEmpty {
                Text(L10n.text("noCallsInRange", language: store.language))
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, alignment: .center)
                    .padding(.top, 30)
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
            } else {
                ForEach(filtered) { call in
                    CallLogRow(call: call, directionText: directionText(call))
                        .listRowSeparator(.hidden)
                        .listRowBackground(Color.clear)
                }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background(Color(uiColor: .systemGroupedBackground))
        .searchable(text: $searchText, prompt: L10n.text("search", language: store.language))
        .navigationTitle(L10n.text("callLog", language: store.language))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                if let exportURL {
                    ShareLink(item: exportURL) {
                        Image(systemName: "square.and.arrow.up")
                    }
                    .accessibilityLabel(L10n.text("exportLog", language: store.language))
                }
            }
        }
        .onChange(of: filtered, initial: true) { _, calls in
            exportURL = writeExportFile(calls)
        }
    }

    private func writeExportFile(_ calls: [PhoneCall]) -> URL? {
        guard !calls.isEmpty else { return nil }
        var lines: [String] = [
            L10n.text("callLog", language: store.language),
            "\(L10n.text("dateRange", language: store.language)): \(L10n.text(range.titleKey, language: store.language))",
            ""
        ]
        for call in calls {
            var parts: [String] = [
                call.date.formatted(date: .numeric, time: .shortened),
                "\(call.contactName) (\(call.phone))",
                directionText(call)
            ]
            if call.duration > 0 { parts.append(durationText(call.duration)) }
            if let sim = store.sims.first(where: { $0.id == call.simID }) { parts.append(sim.name) }
            if call.usedSpeaker == true { parts.append(L10n.text("speakerUsed", language: store.language)) }
            lines.append(parts.joined(separator: " | "))
        }
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("call-log.txt")
        do {
            try lines.joined(separator: "\n").write(to: url, atomically: true, encoding: .utf8)
            return url
        } catch {
            return nil
        }
    }
}

private struct CallLogRow: View {
    @EnvironmentObject private var store: BridgeStore
    let call: PhoneCall
    let directionText: String

    var body: some View {
        HStack(spacing: 12) {
            Avatar(name: call.contactName, phone: call.phone, size: 48)
            VStack(alignment: .leading, spacing: 4) {
                Text(call.contactName).font(.subheadline.weight(.semibold))
                HStack(spacing: 5) {
                    Image(systemName: call.direction == "missed" ? "phone.down.left" : (call.direction == "incoming" ? "phone.arrow.down.left" : "phone.arrow.up.right"))
                    Text(directionText)
                    Text("·")
                    Text(call.date.formatted(date: .abbreviated, time: .shortened))
                    if call.duration > 0 { Text("· \(durationText(call.duration))") }
                }
                .font(.caption)
                .foregroundStyle(call.direction == "missed" ? Color.red : Color.secondary)
                .fixedSize(horizontal: false, vertical: true)
                if let sim = store.sims.first(where: { $0.id == call.simID }) {
                    Text(sim.name).font(.caption2).foregroundStyle(.tertiary)
                }
            }
            Spacer(minLength: 0)
            if let used = call.usedSpeaker {
                Image(systemName: used ? "speaker.wave.2.fill" : "speaker.fill")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
                    .accessibilityLabel(L10n.text("speakerUsed", language: store.language))
            }
        }
        .padding(13)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 17, style: .continuous))
        .padding(.vertical, 3)
    }
}

private struct CallRow: View {
    @EnvironmentObject private var store: BridgeStore
    let call: PhoneCall

    var body: some View {
        HStack(spacing: 12) {
            Avatar(name: call.contactName, phone: call.phone, size: 45)
            VStack(alignment: .leading, spacing: 4) {
                Text(call.contactName).font(.subheadline.weight(.semibold))
                HStack(spacing: 5) {
                    Image(systemName: call.direction == "missed" ? "phone.down.left" : (call.direction == "incoming" ? "phone.arrow.down.left" : "phone.arrow.up.right"))
                    Text(call.date.formatted(date: .abbreviated, time: .shortened))
                    if call.duration > 0 { Text("· \(durationText(call.duration))") }
                }
                .font(.caption)
                .foregroundStyle(call.direction == "missed" ? Color.red : Color.secondary)
                if let sim = store.sims.first(where: { $0.id == call.simID }) {
                    Text(sim.name).font(.caption2).foregroundStyle(.tertiary)
                }
            }
            Spacer()
            Menu {
                if store.sims.isEmpty {
                    Button(L10n.text("call", language: store.language)) {
                        store.sendCall(to: call.contactName, phone: call.phone, simID: call.simID)
                    }
                } else {
                    ForEach(store.sims) { sim in
                        Button("\(L10n.text("call", language: store.language)) · \(sim.name)") {
                            store.sendCall(to: call.contactName, phone: call.phone, simID: sim.id)
                        }
                    }
                }
            } label: {
                Image(systemName: "phone.fill")
                    .font(.subheadline)
                    .foregroundStyle(Color.green)
                    .padding(11)
                    .background(Color.green.opacity(0.11), in: Circle())
            }
            .accessibilityLabel(L10n.text("call", language: store.language))
        }
        .padding(13)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 17, style: .continuous))
        .padding(.vertical, 3)
    }
}

private struct MessagesScreen: View {
    @EnvironmentObject private var store: BridgeStore
    @State private var searchText = ""
    @State private var selectedConversation: PhoneConversation?
    @State private var showingCompose = false
    @State private var showingGlobalSearch = false

    private var filtered: [PhoneConversation] {
        guard !searchText.isEmpty else { return store.conversations.sorted { ($0.latestMessage?.date ?? .distantPast) > ($1.latestMessage?.date ?? .distantPast) } }
        return store.conversations.filter { $0.contactName.localizedCaseInsensitiveContains(searchText) || $0.phone.localizedCaseInsensitiveContains(searchText) }
    }

    var body: some View {
        NavigationStack {
            Group {
                if store.conversations.isEmpty {
                    EmptyState(icon: "message", title: L10n.text("emptyMessages", language: store.language))
                } else {
                    List {
                        if store.isDemoMode { DemoListHeader() }
                        if !searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                            Button { showingGlobalSearch = true } label: {
                                GlobalSearchRow()
                            }
                            .buttonStyle(.plain)
                            .listRowSeparator(.hidden)
                            .listRowBackground(Color.clear)
                        }
                        ForEach(filtered) { conversation in
                            Button { selectedConversation = conversation } label: {
                                MessageRow(conversation: conversation)
                            }
                            .buttonStyle(.plain)
                            .listRowSeparator(.hidden)
                            .listRowBackground(Color.clear)
                        }
                    }
                    .listStyle(.plain)
                    .scrollContentBackground(.hidden)
                    .searchable(text: $searchText, prompt: L10n.text("search", language: store.language))
                }
            }
            .background(Color(uiColor: .systemGroupedBackground))
            .navigationTitle(L10n.text("messages", language: store.language))
            .navigationBarTitleDisplayMode(.large)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button { showingCompose = true } label: { Image(systemName: "square.and.pencil") }
                        .accessibilityLabel(L10n.text("send", language: store.language))
                }
            }
            .sheet(item: $selectedConversation) { conversation in
                ConversationView(conversationID: conversation.id)
                    .environmentObject(store)
            }
            .sheet(isPresented: $showingCompose) {
                ComposeMessageView { conversation in selectedConversation = conversation }
                    .environmentObject(store)
            }
            .sheet(isPresented: $showingGlobalSearch) {
                SearchScreen(initialQuery: searchText)
                    .environmentObject(store)
            }
            .onReceive(NotificationCenter.default.publisher(for: .openBridgeConversation)) { notification in
                guard let id = notification.object as? String,
                      let conversation = store.conversations.first(where: { $0.id == id }) else { return }
                selectedConversation = conversation
            }
        }
    }
}

private struct MessageRow: View {
    @EnvironmentObject private var store: BridgeStore
    let conversation: PhoneConversation

    private var rule: NotificationRule { store.notificationRule(for: conversation.phone) }

    var body: some View {
        HStack(spacing: 12) {
            Avatar(name: conversation.contactName, phone: conversation.phone, size: 48)
            VStack(alignment: .leading, spacing: 4) {
                HStack {
                    Text(conversation.contactName).font(.subheadline.weight(.semibold)).foregroundStyle(.primary)
                    Spacer()
                    if let date = conversation.latestMessage?.date {
                        Text(date.formatted(date: .omitted, time: .shortened)).font(.caption2).foregroundStyle(.tertiary)
                    }
                }
                Text(conversation.latestMessage?.text ?? "")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
                HStack(spacing: 8) {
                    if let sim = store.sims.first(where: { $0.id == conversation.simID }) {
                        Text(sim.name).font(.caption2).foregroundStyle(Color.accentColor)
                    }
                    Label(L10n.text(rule.titleKey, language: store.language), systemImage: rule.icon)
                        .font(.caption2)
                        .foregroundStyle(rule == .muted ? Color.orange : Color.secondary)
                        .accessibilityLabel(Text("\(L10n.text("notifications", language: store.language)): \(L10n.text(rule.titleKey, language: store.language))"))
                }
            }
        }
        .padding(12)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 17, style: .continuous))
        .padding(.vertical, 3)
    }
}

private struct ConversationView: View {
    @EnvironmentObject private var store: BridgeStore
    @Environment(\.dismiss) private var dismiss
    let conversationID: String
    @State private var draft = ""
    @FocusState private var isComposing: Bool

    private var conversation: PhoneConversation? { store.conversations.first(where: { $0.id == conversationID }) }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if store.isDemoMode { DemoListHeader().padding(.horizontal, 16).padding(.top, 10) }
                ScrollViewReader { proxy in
                    ScrollView {
                        LazyVStack(spacing: 10) {
                            ForEach(conversation?.messages.sorted(by: { $0.date < $1.date }) ?? []) { message in
                                MessageBubble(message: message)
                                    .id(message.id)
                            }
                        }
                        .padding(.horizontal, 16)
                        .padding(.vertical, 18)
                    }
                    .onChange(of: conversation?.messages.count ?? 0) { _, _ in
                        if let last = conversation?.messages.last { withAnimation { proxy.scrollTo(last.id, anchor: .bottom) } }
                    }
                }
                composer
            }
            .background(Color(uiColor: .systemGroupedBackground))
            .navigationTitle(conversation?.contactName ?? L10n.text("messages", language: store.language))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button(L10n.text("cancel", language: store.language)) { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    if let conversation {
                        Menu {
                            if store.sims.isEmpty {
                                Text(L10n.text("chooseSIM", language: store.language))
                            } else {
                                ForEach(store.sims) { sim in
                                    Button {
                                        store.setDefaultSIM(sim.id, for: conversation.id)
                                    } label: {
                                        if conversation.simID == sim.id { Label(sim.name, systemImage: "checkmark") } else { Text(sim.name) }
                                    }
                                }
                            }
                            Divider()
                            ForEach(NotificationRule.allCases) { rule in
                                Button {
                                    store.setNotificationRule(rule, for: conversation.phone)
                                } label: {
                                    if store.notificationRule(for: conversation.phone) == rule {
                                        Label(L10n.text(rule.titleKey, language: store.language), systemImage: "checkmark")
                                    } else {
                                        Label(L10n.text(rule.titleKey, language: store.language), systemImage: rule.icon)
                                    }
                                }
                            }
                        } label: {
                            Image(systemName: "simcard")
                        }
                        .accessibilityLabel(L10n.text("chooseSIM", language: store.language))
                    }
                }
            }
        }
    }

    private var composer: some View {
        HStack(alignment: .bottom, spacing: 10) {
            TextField(L10n.text("messagePlaceholder", language: store.language), text: $draft, axis: .vertical)
                .lineLimit(1...5)
                .focused($isComposing)
                .padding(.horizontal, 14)
                .padding(.vertical, 11)
                .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
                .accessibilityLabel(L10n.text("messagePlaceholder", language: store.language))
            Button(action: send) {
                Image(systemName: "arrow.up")
                    .font(.system(size: 16, weight: .bold))
                    .foregroundStyle(.white)
                    .frame(width: 42, height: 42)
                    .background(draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? Color.gray : Color.accentColor, in: Circle())
            }
            .disabled(draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            .accessibilityLabel(L10n.text("send", language: store.language))
        }
        .padding(.horizontal, 14)
        .padding(.top, 10)
        .padding(.bottom, 12)
        .background(.ultraThinMaterial)
    }

    private func send() {
        guard let conversation else { return }
        store.sendReply(to: conversation.id, text: draft, simID: conversation.simID)
        draft = ""
        isComposing = false
    }
}

private struct MessageBubble: View {
    @EnvironmentObject private var store: BridgeStore
    let message: PhoneMessage

    var body: some View {
        if message.deliveryState == .failed {
            Button { store.retryMessage(message.id) } label: { bubble }
                .buttonStyle(.plain)
                .accessibilityHint(Text(L10n.text("messageFailed", language: store.language)))
        } else {
            bubble
        }
    }

    private var bubble: some View {
        HStack {
            if message.isOutgoing { Spacer(minLength: 42) }
            VStack(alignment: message.isOutgoing ? .trailing : .leading, spacing: 5) {
                Text(message.text).font(.body)
                HStack(spacing: 4) {
                    if message.isDemo { Image(systemName: "play.fill") }
                    Text(message.date.formatted(date: .omitted, time: .shortened))
                    if let state = message.deliveryState {
                        Text("·")
                        Image(systemName: state == .waiting ? "clock" : "exclamationmark.circle.fill")
                        Text(L10n.text(state == .waiting ? "messageWaiting" : "messageFailed", language: store.language))
                    }
                }
                .font(.caption2)
                .foregroundStyle(message.isOutgoing ? Color.white.opacity(0.75) : Color.secondary)
            }
            .padding(.horizontal, 13)
            .padding(.vertical, 9)
            .foregroundStyle(message.isOutgoing ? Color.white : Color.primary)
            .background(message.isOutgoing ? Color.accentColor : Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 17, style: .continuous))
            if !message.isOutgoing { Spacer(minLength: 42) }
        }
        .frame(maxWidth: .infinity)
    }
}

private struct ComposeMessageView: View {
    @EnvironmentObject private var store: BridgeStore
    @Environment(\.dismiss) private var dismiss
    @State private var search = ""
    @State private var selected: PhoneContact?
    @State private var text = ""
    var onOpenConversation: (PhoneConversation) -> Void

    private var filtered: [PhoneContact] {
        search.isEmpty ? store.contacts : store.contacts.filter { $0.name.localizedCaseInsensitiveContains(search) || $0.phone.localizedCaseInsensitiveContains(search) }
    }

    var body: some View {
        NavigationStack {
            Group {
                if let selected {
                    VStack(spacing: 0) {
                        HStack(spacing: 10) {
                            Avatar(name: selected.name, phone: selected.phone, size: 38)
                            VStack(alignment: .leading) {
                                Text(selected.name).font(.subheadline.weight(.semibold))
                                Text(selected.phone).font(.caption).foregroundStyle(.secondary)
                            }
                            Spacer()
                            Button(L10n.text("cancel", language: store.language)) { self.selected = nil }
                                .font(.caption)
                        }
                        .padding(15)
                        TextField(L10n.text("messagePlaceholder", language: store.language), text: $text, axis: .vertical)
                            .lineLimit(3...8)
                            .padding(14)
                            .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                            .padding(.horizontal, 15)
                        Spacer()
                        Button {
                            let conversation = store.openConversation(with: selected)
                            store.sendReply(to: conversation.id, text: text, simID: conversation.simID)
                            onOpenConversation(conversation)
                            dismiss()
                        } label: {
                            Label(L10n.text("send", language: store.language), systemImage: "arrow.up.circle.fill")
                                .font(.headline)
                                .frame(maxWidth: .infinity)
                                .padding(14)
                                .background(Color.accentColor, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                                .foregroundStyle(.white)
                        }
                        .disabled(text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        .padding(15)
                    }
                } else if filtered.isEmpty {
                    EmptyState(icon: "person.crop.circle.badge.questionmark", title: L10n.text("emptyContacts", language: store.language))
                } else {
                    List(filtered) { contact in
                        Button { selected = contact } label: {
                            HStack(spacing: 12) {
                                Avatar(name: contact.name, phone: contact.phone, size: 40)
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(contact.name).foregroundStyle(.primary)
                                    Text(contact.phone).font(.caption).foregroundStyle(.secondary)
                                }
                            }
                        }
                    }
                    .listStyle(.plain)
                    .searchable(text: $search, prompt: L10n.text("search", language: store.language))
                }
            }
            .navigationTitle(L10n.text("messages", language: store.language))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .topBarLeading) { Button(L10n.text("cancel", language: store.language)) { dismiss() } } }
        }
    }
}

private struct ContactsScreen: View {
    @EnvironmentObject private var store: BridgeStore
    @State private var searchText = ""
    @State private var selectedContact: PhoneContact?
    @State private var showingGlobalSearch = false

    private var filtered: [PhoneContact] {
        guard !searchText.isEmpty else { return store.contacts.sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending } }
        return store.contacts.filter { $0.name.localizedCaseInsensitiveContains(searchText) || $0.phone.localizedCaseInsensitiveContains(searchText) }
    }

    var body: some View {
        NavigationStack {
            Group {
                if store.contacts.isEmpty {
                    EmptyState(icon: "person.2", title: L10n.text("emptyContacts", language: store.language))
                } else {
                    List {
                        if store.isDemoMode { DemoListHeader() }
                        if !searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                            Button { showingGlobalSearch = true } label: {
                                GlobalSearchRow()
                            }
                            .buttonStyle(.plain)
                            .listRowSeparator(.hidden)
                            .listRowBackground(Color.clear)
                        }
                        ForEach(filtered) { contact in
                            Button { selectedContact = contact } label: {
                                HStack(spacing: 12) {
                                    Avatar(name: contact.name, phone: contact.phone, size: 43)
                                    VStack(alignment: .leading, spacing: 3) {
                                        Text(contact.name).font(.subheadline.weight(.semibold)).foregroundStyle(.primary)
                                        Text(contact.phone).font(.caption).foregroundStyle(.secondary)
                                    }
                                    Spacer()
                                    Image(systemName: "chevron.right").font(.caption.weight(.semibold)).foregroundStyle(.tertiary)
                                }
                                .padding(.vertical, 4)
                            }
                            .buttonStyle(.plain)
                            .listRowSeparator(.hidden)
                            .listRowBackground(Color.clear)
                        }
                    }
                    .listStyle(.plain)
                    .scrollContentBackground(.hidden)
                    .searchable(text: $searchText, prompt: L10n.text("search", language: store.language))
                }
            }
            .background(Color(uiColor: .systemGroupedBackground))
            .navigationTitle(L10n.text("contacts", language: store.language))
            .navigationBarTitleDisplayMode(.large)
            .sheet(item: $selectedContact) { contact in ContactDetailView(contact: contact).environmentObject(store) }
            .sheet(isPresented: $showingGlobalSearch) {
                SearchScreen(initialQuery: searchText)
                    .environmentObject(store)
            }
        }
    }
}

/// Row shown inside the message and contact search results to open the combined Search screen.
private struct GlobalSearchRow: View {
    @EnvironmentObject private var store: BridgeStore

    var body: some View {
        HStack(spacing: 11) {
            ZStack {
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .fill(Color.accentColor.opacity(0.12))
                    .frame(width: 35, height: 35)
                Image(systemName: "magnifyingglass")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(Color.accentColor)
            }
            Text(L10n.text("searchAll", language: store.language))
                .font(.subheadline.weight(.medium))
                .foregroundStyle(.primary)
                .lineLimit(2)
            Spacer(minLength: 0)
            Image(systemName: "chevron.right").font(.caption.weight(.semibold)).foregroundStyle(.tertiary)
        }
        .padding(12)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 17, style: .continuous))
        .padding(.vertical, 3)
        .accessibilityElement(children: .combine)
    }
}

private struct ContactDetailView: View {
    @EnvironmentObject private var store: BridgeStore
    @Environment(\.dismiss) private var dismiss
    let contact: PhoneContact

    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                Avatar(name: contact.name, phone: contact.phone, size: 86)
                    .padding(.top, 28)
                Text(contact.name).font(.title2.bold())
                Text(contact.phone).font(.subheadline).foregroundStyle(.secondary)
                HStack(spacing: 12) {
                    Menu {
                        if store.sims.isEmpty {
                            Button(L10n.text("call", language: store.language)) {
                                store.sendCall(to: contact.name, phone: contact.phone, simID: nil)
                            }
                        } else {
                            ForEach(store.sims) { sim in
                                Button("\(L10n.text("call", language: store.language)) · \(sim.name)") {
                                    store.sendCall(to: contact.name, phone: contact.phone, simID: sim.id)
                                }
                            }
                        }
                    } label: {
                        Label(L10n.text("call", language: store.language), systemImage: "phone.fill")
                            .frame(maxWidth: .infinity).padding(13).background(Color.green, in: RoundedRectangle(cornerRadius: 14)).foregroundStyle(.white)
                    }
                    Button {
                        let conversation = store.openConversation(with: contact)
                        dismiss()
                        NotificationCenter.default.post(name: .openBridgeConversation, object: conversation.id)
                    } label: {
                        Label(L10n.text("messages", language: store.language), systemImage: "message.fill")
                            .frame(maxWidth: .infinity).padding(13).background(Color.accentColor, in: RoundedRectangle(cornerRadius: 14)).foregroundStyle(.white)
                    }
                }
                .font(.subheadline.weight(.semibold))
                .padding(.horizontal, 20)
                notificationRuleCard
                    .padding(.horizontal, 20)
                if store.isDemoMode { DemoNotice().padding(.horizontal, 20) }
                Spacer()
            }
            .frame(maxWidth: .infinity)
            .background(Color(uiColor: .systemGroupedBackground))
            .navigationTitle(L10n.text("contacts", language: store.language))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .topBarLeading) { Button(L10n.text("cancel", language: store.language)) { dismiss() } } }
        }
    }

    private var notificationRuleCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label(L10n.text("notifications", language: store.language), systemImage: "bell")
                .font(.caption.weight(.semibold))
                .foregroundStyle(.secondary)
            Picker(L10n.text("notifications", language: store.language), selection: Binding(
                get: { store.notificationRule(for: contact.phone) },
                set: { store.setNotificationRule($0, for: contact.phone) }
            )) {
                ForEach(NotificationRule.allCases) { rule in
                    Text(L10n.text(rule.titleKey, language: store.language)).tag(rule)
                }
            }
            .pickerStyle(.segmented)
        }
        .padding(14)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

private struct CallDetailView: View {
    @EnvironmentObject private var store: BridgeStore
    @Environment(\.dismiss) private var dismiss
    let call: PhoneCall

    private var directionText: String {
        switch call.direction {
        case "missed": return L10n.text("missedCall", language: store.language)
        case "incoming": return L10n.text("incomingCall", language: store.language)
        default: return L10n.text("outgoingCall", language: store.language)
        }
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                Avatar(name: call.contactName, phone: call.phone, size: 86)
                    .padding(.top, 28)
                Text(call.contactName).font(.title2.bold())
                Text(call.phone).font(.subheadline).foregroundStyle(.secondary)
                VStack(spacing: 0) {
                    detailRow(icon: call.direction == "missed" ? "phone.down.left" : (call.direction == "incoming" ? "phone.arrow.down.left" : "phone.arrow.up.right"), title: directionText, color: call.direction == "missed" ? .red : .green)
                    Divider().padding(.leading, 42)
                    detailRow(icon: "clock", title: call.date.formatted(date: .abbreviated, time: .shortened), color: .secondary)
                    if call.duration > 0 {
                        Divider().padding(.leading, 42)
                        detailRow(icon: "timer", title: durationText(call.duration), color: .secondary)
                    }
                    if let sim = store.sims.first(where: { $0.id == call.simID }) {
                        Divider().padding(.leading, 42)
                        detailRow(icon: "simcard", title: sim.name, color: .accentColor)
                    }
                    if let used = call.usedSpeaker {
                        Divider().padding(.leading, 42)
                        detailRow(icon: used ? "speaker.wave.2.fill" : "speaker.fill", title: used ? "Played on iPhone speaker" : "Played on iPhone earpiece", color: .secondary)
                    }
                }
                .padding(.horizontal, 14)
                .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                .padding(.horizontal, 20)
                if store.isDemoMode { DemoNotice().padding(.horizontal, 20) }
                Spacer()
            }
            .frame(maxWidth: .infinity)
            .background(Color(uiColor: .systemGroupedBackground))
            .navigationTitle(L10n.text("calls", language: store.language))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .topBarLeading) { Button(L10n.text("cancel", language: store.language)) { dismiss() } } }
        }
    }

    private func detailRow(icon: String, title: String, color: Color) -> some View {
        HStack(spacing: 10) {
            Image(systemName: icon).foregroundStyle(color).frame(width: 22)
            Text(title).font(.subheadline)
            Spacer()
        }
        .padding(.vertical, 12)
    }
}

private struct SearchScreen: View {
    @EnvironmentObject private var store: BridgeStore
    @Environment(\.dismiss) private var dismiss
    @State private var query: String
    @State private var recentSearches: [String]
    @State private var selectedConversation: PhoneConversation?
    @State private var selectedContact: PhoneContact?
    @State private var selectedCall: PhoneCall?

    private static let recentKey = "bridge.recentSearches"

    init(initialQuery: String) {
        _query = State(initialValue: initialQuery)
        _recentSearches = State(initialValue: UserDefaults.standard.stringArray(forKey: SearchScreen.recentKey) ?? [])
    }

    private var trimmedQuery: String {
        query.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private var messageResults: [(conversation: PhoneConversation, message: PhoneMessage)] {
        guard !trimmedQuery.isEmpty else { return [] }
        var results: [(PhoneConversation, PhoneMessage)] = []
        for conversation in store.conversations {
            for message in conversation.messages where message.text.localizedCaseInsensitiveContains(trimmedQuery) {
                results.append((conversation, message))
            }
        }
        return results
            .sorted { $0.1.date > $1.1.date }
            .prefix(20)
            .map { $0 }
    }

    private var callResults: [PhoneCall] {
        guard !trimmedQuery.isEmpty else { return [] }
        return store.calls.filter {
            $0.contactName.localizedCaseInsensitiveContains(trimmedQuery) || $0.phone.localizedCaseInsensitiveContains(trimmedQuery)
        }
    }

    private var contactResults: [PhoneContact] {
        guard !trimmedQuery.isEmpty else { return [] }
        return store.contacts.filter {
            $0.name.localizedCaseInsensitiveContains(trimmedQuery) || $0.phone.localizedCaseInsensitiveContains(trimmedQuery)
        }
    }

    private var hasResults: Bool {
        !messageResults.isEmpty || !callResults.isEmpty || !contactResults.isEmpty
    }

    var body: some View {
        NavigationStack {
            List {
                if trimmedQuery.isEmpty {
                    if recentSearches.isEmpty {
                        Text(L10n.text("searchAll", language: store.language))
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .frame(maxWidth: .infinity, alignment: .center)
                            .padding(.top, 30)
                            .listRowBackground(Color.clear)
                            .listRowSeparator(.hidden)
                    } else {
                        Section {
                            ForEach(recentSearches, id: \.self) { term in
                                Button {
                                    query = term
                                    record(term)
                                } label: {
                                    SearchResultRow(icon: "clock.arrow.circlepath", color: .secondary, title: term, subtitle: nil)
                                }
                                .buttonStyle(.plain)
                                .listRowSeparator(.hidden)
                                .listRowBackground(Color.clear)
                            }
                        } header: {
                            HStack {
                                Text(L10n.text("recentSearches", language: store.language))
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.secondary)
                                Spacer()
                                Button(L10n.text("clear", language: store.language)) {
                                    recentSearches = []
                                    UserDefaults.standard.removeObject(forKey: Self.recentKey)
                                }
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(Color.accentColor)
                            }
                            .textCase(nil)
                        }
                    }
                } else if !hasResults {
                    Text(L10n.text("noResults", language: store.language))
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .center)
                        .padding(.top, 30)
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                } else {
                    if !messageResults.isEmpty {
                        Section {
                            ForEach(messageResults, id: \.message.id) { result in
                                Button {
                                    record(trimmedQuery)
                                    selectedConversation = result.conversation
                                } label: {
                                    SearchResultRow(
                                        icon: result.message.isOutgoing ? "arrow.up.message.fill" : "message.fill",
                                        color: .blue,
                                        title: result.conversation.contactName,
                                        subtitle: result.message.text
                                    )
                                }
                                .buttonStyle(.plain)
                                .listRowSeparator(.hidden)
                                .listRowBackground(Color.clear)
                            }
                        } header: {
                            searchSectionHeader(L10n.text("messages", language: store.language))
                        }
                    }
                    if !callResults.isEmpty {
                        Section {
                            ForEach(callResults) { call in
                                Button {
                                    record(trimmedQuery)
                                    selectedCall = call
                                } label: {
                                    SearchResultRow(
                                        icon: call.direction == "missed" ? "phone.down.left.fill" : "phone.fill",
                                        color: call.direction == "missed" ? .red : .green,
                                        title: call.contactName,
                                        subtitle: call.date.formatted(date: .abbreviated, time: .shortened)
                                    )
                                }
                                .buttonStyle(.plain)
                                .listRowSeparator(.hidden)
                                .listRowBackground(Color.clear)
                            }
                        } header: {
                            searchSectionHeader(L10n.text("calls", language: store.language))
                        }
                    }
                    if !contactResults.isEmpty {
                        Section {
                            ForEach(contactResults) { contact in
                                Button {
                                    record(trimmedQuery)
                                    selectedContact = contact
                                } label: {
                                    SearchResultRow(
                                        icon: "person.crop.circle.fill",
                                        color: .orange,
                                        title: contact.name,
                                        subtitle: contact.phone
                                    )
                                }
                                .buttonStyle(.plain)
                                .listRowSeparator(.hidden)
                                .listRowBackground(Color.clear)
                            }
                        } header: {
                            searchSectionHeader(L10n.text("contacts", language: store.language))
                        }
                    }
                }
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
            .background(Color(uiColor: .systemGroupedBackground))
            .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: L10n.text("searchAll", language: store.language))
            .onSubmit(of: .search) { record(trimmedQuery) }
            .navigationTitle(L10n.text("search", language: store.language))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button(L10n.text("cancel", language: store.language)) { dismiss() }
                }
            }
            .sheet(item: $selectedConversation) { conversation in
                ConversationView(conversationID: conversation.id).environmentObject(store)
            }
            .sheet(item: $selectedContact) { contact in
                ContactDetailView(contact: contact).environmentObject(store)
            }
            .sheet(item: $selectedCall) { call in
                CallDetailView(call: call).environmentObject(store)
            }
        }
    }

    private func searchSectionHeader(_ title: String) -> some View {
        Text(title)
            .font(.caption.weight(.semibold))
            .foregroundStyle(.secondary)
            .textCase(nil)
    }

    private func record(_ term: String) {
        let value = term.trimmingCharacters(in: .whitespacesAndNewlines)
        guard value.count >= 2 else { return }
        recentSearches.removeAll { $0.caseInsensitiveCompare(value) == .orderedSame }
        recentSearches.insert(value, at: 0)
        if recentSearches.count > 6 { recentSearches = Array(recentSearches.prefix(6)) }
        UserDefaults.standard.set(recentSearches, forKey: Self.recentKey)
    }
}

private struct SearchResultRow: View {
    let icon: String
    let color: Color
    let title: String
    let subtitle: String?

    var body: some View {
        HStack(spacing: 11) {
            ZStack {
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .fill(color.opacity(0.13))
                    .frame(width: 35, height: 35)
                Image(systemName: icon)
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(color)
            }
            VStack(alignment: .leading, spacing: 3) {
                Text(title)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.primary)
                    .lineLimit(1)
                if let subtitle, !subtitle.isEmpty {
                    Text(subtitle)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(2)
                }
            }
            Spacer(minLength: 0)
            Image(systemName: "chevron.right")
                .font(.caption.weight(.semibold))
                .foregroundStyle(.tertiary)
        }
        .padding(12)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 17, style: .continuous))
        .padding(.vertical, 3)
        .accessibilityElement(children: .combine)
    }
}

private extension Notification.Name {
    static let openBridgeConversation = Notification.Name("openBridgeConversation")
}

private struct SettingsScreen: View {
    @EnvironmentObject private var store: BridgeStore
    @State private var showingDeleteConfirmation = false
    @State private var showingForgetConfirmation = false
    @State private var showingPairing = false

    var body: some View {
        NavigationStack {
            Form {
                Section(L10n.text("connection", language: store.language)) {
                    HStack(spacing: 12) {
                        Image(systemName: store.isConnected ? "dot.radiowaves.left.and.right" : (store.isSearching ? "antenna.radiowaves.left.and.right" : "antenna.radiowaves.left.and.right.slash"))
                            .foregroundStyle(store.isConnected ? Color.green : (store.isSearching ? Color.accentColor : Color.secondary))
                        VStack(alignment: .leading, spacing: 3) {
                            Text(store.isDemoMode ? L10n.text("demo", language: store.language) : (store.isConnected ? L10n.text("paired", language: store.language) : L10n.text("notConnected", language: store.language)))
                            Text(store.statusMessage.isEmpty ? L10n.text("directEncrypted", language: store.language) : L10n.connectionStatus(store.statusMessage, language: store.language))
                                .font(.caption).foregroundStyle(.secondary)
                        }
                    }
                    if !store.isPaired || !store.isConnected {
                        Button { showingPairing = true } label: {
                            Label(L10n.text("connectPhone", language: store.language), systemImage: "qrcode.viewfinder")
                        }
                    }
                    if store.isPaired && !store.isConnected && !store.isDemoMode {
                        if store.isNearby {
                            Button { store.reconnectNow() } label: {
                                Label(L10n.text("reconnectNow", language: store.language), systemImage: "arrow.triangle.2.circlepath")
                            }
                        }
                        Text(L10n.text("autoReconnectInfo", language: store.language))
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                    if store.isPaired || store.isDemoMode {
                        Button(role: .destructive) { showingForgetConfirmation = true } label: {
                            Label(L10n.text("disconnect", language: store.language), systemImage: "link.badge.minus")
                        }
                    }
                }

                Section(L10n.text("privacy", language: store.language)) {
                    Text(L10n.text("privacyDetail", language: store.language))
                        .font(.footnote).foregroundStyle(.secondary)
                    Button(role: .destructive) { showingDeleteConfirmation = true } label: {
                        Label(L10n.text("deleteCopies", language: store.language), systemImage: "trash")
                    }
                    .disabled(store.contacts.isEmpty && store.conversations.isEmpty && store.calls.isEmpty)
                }

                Section(L10n.text("callAudio", language: store.language)) {
                    Text(L10n.text("audioUnavailable", language: store.language))
                        .font(.footnote).foregroundStyle(.secondary)
                    if store.callAudioCapability == .twoWay || store.callAudioCapability == .downlinkOnly {
                        Label(L10n.text("audioListenOnly", language: store.language), systemImage: "speaker.wave.2.fill")
                            .foregroundStyle(.orange)
                    } else if store.callAudioCapability == .unsupported {
                        Label(L10n.text("audioNotSupported", language: store.language), systemImage: "exclamationmark.triangle.fill")
                            .foregroundStyle(.orange)
                    }
                    // The microphone direction is its own capability, proven by the Android
                    // phone's tone test — never assumed from permissions or a local track.
                    if store.canSendMicrophone {
                        Label(L10n.text("audioUplinkWorks", language: store.language), systemImage: "mic.fill")
                            .foregroundStyle(.green)
                    } else if store.callAudioUplink == .rejected {
                        Label(L10n.text("audioUplinkFallback", language: store.language), systemImage: "mic.slash.fill")
                            .foregroundStyle(.orange)
                    } else {
                        Label(L10n.text("audioUplinkUnverified", language: store.language), systemImage: "mic.badge.xmark")
                            .foregroundStyle(.secondary)
                    }
                    if let detail = store.callAudioDetail, !detail.isEmpty, detail != "ended" {
                        Text(detail)
                            .font(.caption).foregroundStyle(.secondary)
                    }
                    if store.isCallAudioLive {
                        HStack(spacing: 12) {
                            Label(L10n.text("audioLiveNow", language: store.language), systemImage: "waveform")
                                .foregroundStyle(Color.accentColor)
                            Spacer(minLength: 0)
                            Button {
                                store.toggleCallMute()
                            } label: {
                                Image(systemName: store.callAudio.isMuted ? "mic.slash.fill" : "mic.fill")
                                    .font(.title3.weight(.semibold))
                                    .foregroundStyle(store.callAudio.isMuted ? Color.red : .secondary)
                                    .frame(width: 36, height: 36)
                                    .background((store.callAudio.isMuted ? Color.red : Color.secondary).opacity(0.12), in: Circle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(L10n.text("audioMute", language: store.language))
                            Button {
                                store.toggleCallSpeaker()
                            } label: {
                                Image(systemName: store.isCallSpeakerOn ? "speaker.wave.2.fill" : "speaker.fill")
                                    .font(.title3.weight(.semibold))
                                    .foregroundStyle(store.isCallSpeakerOn ? Color.accentColor : .secondary)
                                    .frame(width: 36, height: 36)
                                    .background((store.isCallSpeakerOn ? Color.accentColor : Color.secondary).opacity(0.12), in: Circle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(L10n.text("audioLiveNow", language: store.language))
                            AudioRoutePicker()
                                .frame(width: 30, height: 30)
                                .accessibilityLabel(L10n.text("audioRoutePicker", language: store.language))
                        }
                        Text(store.isCallAudioOverWiFi ? L10n.text("audioPathWiFi", language: store.language) : L10n.text("audioPathBluetooth", language: store.language))
                            .font(.caption).foregroundStyle(.secondary)
                        if let gateway = store.callAudioGatewayLabel {
                            Label(gateway, systemImage: "arrow.left.arrow.right")
                                .font(.caption).foregroundStyle(.secondary)
                        }
                    }
                    Menu {
                        Button(L10n.text("audioGood", language: store.language)) { store.reportAudioQuality("good") }
                        Button(L10n.text("audioPoor", language: store.language)) { store.reportAudioQuality("problem") }
                    } label: {
                        Label(L10n.text("audioReport", language: store.language), systemImage: "waveform.badge.magnifyingglass")
                    }
                    .disabled(!store.isConnected)
                    Text(L10n.text("reconnectTone", language: store.language))
                        .font(.footnote).foregroundStyle(.secondary)
                }

                Section(L10n.text("androidDevice", language: store.language)) {
                    if store.isConnected {
                        if let battery = store.androidBattery {
                            Label(
                                store.androidCharging
                                    ? L10n.text("androidCharging", language: store.language).replacingOccurrences(of: "{level}", with: String(battery))
                                    : L10n.text("androidBattery", language: store.language).replacingOccurrences(of: "{level}", with: String(battery)),
                                systemImage: store.androidCharging ? "battery.100percent.bolt" : "battery.100percent"
                            )
                        }
                        if let lastSync = store.androidLastSync {
                            Label(
                                L10n.text("androidLastSync", language: store.language)
                                    .replacingOccurrences(of: "{time}", with: lastSync.formatted(date: .abbreviated, time: .shortened)),
                                systemImage: "arrow.triangle.2.circlepath"
                            ).foregroundStyle(.secondary)
                        }
                        if store.contactsAccessDenied {
                            Label(L10n.text("contactsAccessDeniedIOS", language: store.language), systemImage: "person.slash")
                                .foregroundStyle(.orange)
                        }
                        if !store.sims.isEmpty {
                            ForEach(store.sims, id: \.id) { sim in
                                Label(sim.name + (sim.number.isEmpty ? "" : " · " + sim.number), systemImage: "simcard")
                            }
                        }
                    } else {
                        Text(L10n.text("androidDeviceOffline", language: store.language))
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                }

                Section(L10n.text("language", language: store.language)) {
                    Picker(L10n.text("language", language: store.language), selection: $store.language) {
                        ForEach(AppLanguage.allCases) { language in
                            Text(language.nativeName).tag(language)
                        }
                    }
                }

                Section {
                    HStack {
                        Text(L10n.text("appName", language: store.language))
                        Spacer()
                        Text("1.0").foregroundStyle(.secondary)
                    }
                    HStack(spacing: 8) {
                        Image(systemName: "lock.fill").foregroundStyle(Color.accentColor)
                        Text(L10n.text("noServer", language: store.language))
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                }
            }
            .navigationTitle(L10n.text("settings", language: store.language))
            .navigationBarTitleDisplayMode(.large)
            .sheet(isPresented: $showingPairing) {
                PairingView().environmentObject(store).presentationDetents([.large]).presentationDragIndicator(.visible)
            }
            .confirmationDialog(L10n.text("deleteConfirm", language: store.language), isPresented: $showingDeleteConfirmation, titleVisibility: .visible) {
                Button(L10n.text("delete", language: store.language), role: .destructive) { store.clearLocalCopies() }
                Button(L10n.text("cancel", language: store.language), role: .cancel) { }
            }
            .confirmationDialog(L10n.text("disconnectConfirm", language: store.language), isPresented: $showingForgetConfirmation, titleVisibility: .visible) {
                Button(L10n.text("disconnect", language: store.language), role: .destructive) { store.forgetPhone() }
                Button(L10n.text("cancel", language: store.language), role: .cancel) { }
            }
        }
    }
}

private struct PairingView: View {
    @EnvironmentObject private var store: BridgeStore
    @Environment(\.dismiss) private var dismiss
    @State private var cameraAuthorized = AVCaptureDevice.authorizationStatus(for: .video) == .authorized
    @State private var cameraAvailable = AVCaptureDevice.default(for: .video) != nil
    @State private var preferManualEntry = false
    @State private var manualCode = ""
    @State private var scannedCode = ""
    @State private var alertMessage: String?
    @State private var showingConsent = false
    @State private var showingPermissionAlert = false
    @FocusState private var manualCodeFocused: Bool

    var body: some View {
        NavigationStack {
            VStack(spacing: 18) {
                VStack(spacing: 8) {
                    Image(systemName: "qrcode.viewfinder")
                        .font(.system(size: 35, weight: .medium))
                        .foregroundStyle(Color.accentColor)
                    Text(L10n.text("scanQR", language: store.language)).font(.title3.bold())
                    Text(L10n.text("pairingInstructions", language: store.language))
                        .font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
                }
                .padding(.horizontal, 24)
                .padding(.top, 12)

                Group {
                    if Self.isSimulator || !cameraAvailable || preferManualEntry {
                        ZStack {
                            RoundedRectangle(cornerRadius: 24, style: .continuous)
                                .fill(Color(uiColor: .secondarySystemGroupedBackground))
                            VStack(spacing: 12) {
                                Image(systemName: "camera.badge.ellipsis")
                                    .font(.system(size: 32, weight: .medium))
                                    .foregroundStyle(Color.secondary)
                                Text(L10n.text(Self.isSimulator ? "simulatorNoCameraHint" : "cameraUnavailableHint", language: store.language))
                                    .font(.subheadline)
                                    .foregroundStyle(.secondary)
                                    .multilineTextAlignment(.center)
                                    .padding(.horizontal, 26)
                                    .fixedSize(horizontal: false, vertical: true)
                            }
                        }
                        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Color.primary.opacity(0.06), lineWidth: 1))
                    } else if cameraAuthorized {
                        QRCodeScanner { code in
                            scannedCode = code
                            validateCode()
                        }
                        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(Color.accentColor.opacity(0.35), lineWidth: 2))
                    } else {
                        ZStack {
                            RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Color.black)
                            VStack(spacing: 12) {
                                Image(systemName: "camera.fill").font(.largeTitle).foregroundStyle(.white.opacity(0.8))
                                Text(L10n.text("permissionNeeded", language: store.language))
                                    .font(.subheadline).foregroundStyle(.white).multilineTextAlignment(.center)
                                    .padding(.horizontal, 22)
                                Button(L10n.text("openSettings", language: store.language)) {
                                    if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
                                }
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.white)
                            }
                        }
                    }
                }
                .frame(maxWidth: .infinity)
                .frame(height: 240)
                .padding(.horizontal, 20)

                if !Self.isSimulator && cameraAvailable && cameraAuthorized && !preferManualEntry {
                    Button(L10n.text("enterCodeInstead", language: store.language)) {
                        preferManualEntry = true
                        manualCodeFocused = true
                    }
                    .font(.footnote.weight(.semibold))
                    .padding(.top, -4)
                }

                VStack(alignment: .leading, spacing: 8) {
                    HStack {
                        Text(L10n.text("pairingCode", language: store.language))
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.secondary)
                        Spacer()
                        Button {
                            pastePairingCode()
                        } label: {
                            Label(L10n.text("paste", language: store.language), systemImage: "doc.on.clipboard")
                                .font(.caption.weight(.semibold))
                        }
                        .buttonStyle(.borderless)
                    }
                    HStack(spacing: 10) {
                        TextField(L10n.text("pastePairingCode", language: store.language), text: $manualCode, axis: .vertical)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .textContentType(.URL)
                            .lineLimit(1...3)
                            .font(.footnote.monospaced())
                            .focused($manualCodeFocused)
                            .padding(12)
                            .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 13, style: .continuous))
                        Button {
                            scannedCode = manualCode
                            validateCode()
                        } label: {
                            Image(systemName: "arrow.right.circle.fill").font(.title2).foregroundStyle(Color.accentColor)
                        }
                        .disabled(manualCode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                }
                .padding(.horizontal, 20)

                Text(L10n.text("pairingIDNote", language: store.language))
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 26)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
            }
            .background(Color(uiColor: .systemGroupedBackground))
            .navigationTitle(L10n.text("connectPhone", language: store.language))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .topBarLeading) { Button(L10n.text("cancel", language: store.language)) { dismiss() } } }
            .confirmationDialog(L10n.text("consentTitle", language: store.language), isPresented: $showingConsent, titleVisibility: .visible) {
                Button(L10n.text("allowSync", language: store.language)) {
                    do {
                        try store.beginPairing(with: scannedCode)
                        dismiss()
                    } catch {
                        alertMessage = L10n.text("invalidPairingCode", language: store.language)
                    }
                }
                Button(L10n.text("cancel", language: store.language), role: .cancel) { }
            } message: {
                Text(L10n.text("consentBody", language: store.language))
            }
            .alert(L10n.text("appName", language: store.language), isPresented: Binding(get: { alertMessage != nil }, set: { if !$0 { alertMessage = nil } })) {
                Button(L10n.text("ok", language: store.language), role: .cancel) { alertMessage = nil }
            } message: { Text(alertMessage ?? "") }
            .alert(L10n.text("permissionNeeded", language: store.language), isPresented: $showingPermissionAlert) {
                Button(L10n.text("ok", language: store.language), role: .cancel) { }
            }
            .onAppear(perform: requestCameraIfNeeded)
        }
    }

    private static let isSimulator: Bool = {
        #if targetEnvironment(simulator)
        return true
        #else
        return false
        #endif
    }()

    private func requestCameraIfNeeded() {
        cameraAvailable = AVCaptureDevice.default(for: .video) != nil
        prefillFromClipboard()
        guard cameraAvailable, !Self.isSimulator else {
            manualCodeFocused = true
            return
        }
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized: cameraAuthorized = true
        case .notDetermined:
            AVCaptureDevice.requestAccess(for: .video) { granted in
                DispatchQueue.main.async { cameraAuthorized = granted }
            }
        case .denied, .restricted:
            cameraAuthorized = false
        @unknown default: cameraAuthorized = false
        }
    }

    /// Offers a pairing link already on the clipboard, so it only needs to be confirmed.
    private func prefillFromClipboard() {
        guard manualCode.isEmpty,
              let clip = UIPasteboard.general.string?.trimmingCharacters(in: .whitespacesAndNewlines),
              !clip.isEmpty else { return }
        manualCode = clip
    }

    private func pastePairingCode() {
        let clip = UIPasteboard.general.string?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !clip.isEmpty else {
            alertMessage = L10n.text("clipboardEmpty", language: store.language)
            return
        }
        manualCode = clip
        scannedCode = clip
        validateCode()
    }

    private func validateCode() {
        let trimmed = scannedCode.trimmingCharacters(in: .whitespacesAndNewlines)
        if PairingPayload.isIDOnly(trimmed) {
            alertMessage = L10n.text("pairingIDOnlyHint", language: store.language)
            return
        }
        do {
            _ = try PairingPayload.parse(trimmed)
            showingConsent = true
        } catch {
            alertMessage = L10n.text("invalidPairingCode", language: store.language)
        }
    }
}

private struct QRCodeScanner: UIViewControllerRepresentable {
    var onCode: (String) -> Void

    func makeUIViewController(context: Context) -> QRScannerController {
        let controller = QRScannerController()
        controller.onCode = onCode
        return controller
    }

    func updateUIViewController(_ uiViewController: QRScannerController, context: Context) {
        uiViewController.onCode = onCode
    }
}

/// SwiftUI wrapper for the system AirPlay route picker, so AirPods can take the relayed
/// call audio from inside the app's call-audio controls.
private struct AudioRoutePicker: UIViewRepresentable {
    func makeUIView(context: Context) -> AVRoutePickerView { AVRoutePickerView() }
    func updateUIView(_ uiView: AVRoutePickerView, context: Context) { }
}

private final class QRScannerController: UIViewController, AVCaptureMetadataOutputObjectsDelegate {
    var onCode: ((String) -> Void)?
    private let session = AVCaptureSession()
    private var previewLayer: AVCaptureVideoPreviewLayer?
    private var hasConfigured = false
    private var hasReportedCode = false

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        configureCamera()
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        previewLayer?.frame = view.bounds
    }

    private func configureCamera() {
        guard !hasConfigured else { return }
        hasConfigured = true
        guard let camera = AVCaptureDevice.default(for: .video),
              let input = try? AVCaptureDeviceInput(device: camera),
              session.canAddInput(input) else { return }
        session.addInput(input)
        let output = AVCaptureMetadataOutput()
        guard session.canAddOutput(output) else { return }
        session.addOutput(output)
        output.setMetadataObjectsDelegate(self, queue: .main)
        output.metadataObjectTypes = [.qr]
        let layer = AVCaptureVideoPreviewLayer(session: session)
        layer.videoGravity = .resizeAspectFill
        view.layer.addSublayer(layer)
        previewLayer = layer
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in self?.session.startRunning() }
    }

    func metadataOutput(_ output: AVCaptureMetadataOutput, didOutput metadataObjects: [AVMetadataObject], from connection: AVCaptureConnection) {
        guard !hasReportedCode,
              let object = metadataObjects.first as? AVMetadataMachineReadableCodeObject,
              let code = object.stringValue else { return }
        hasReportedCode = true
        onCode?(code)
    }

    deinit {
        if session.isRunning { session.stopRunning() }
    }
}

private struct EmptyState: View {
    @EnvironmentObject private var store: BridgeStore
    let icon: String
    let title: String

    var body: some View {
        VStack(spacing: 10) {
            Image(systemName: icon).font(.system(size: 36, weight: .regular)).foregroundStyle(Color.accentColor.opacity(0.75))
            Text(title).font(.headline)
            Text(L10n.text("emptyHint", language: store.language))
                .font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
                .padding(.horizontal, 34)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .padding(28)
    }
}

private struct DemoListHeader: View {
    @EnvironmentObject private var store: BridgeStore
    var body: some View {
        HStack(spacing: 7) {
            Image(systemName: "play.fill")
            Text(L10n.text("demoOnly", language: store.language))
        }
        .font(.caption.weight(.semibold))
        .foregroundStyle(.orange)
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
    }
}

private struct CompactCallRow: View {
    let call: PhoneCall
    var body: some View {
        HStack(spacing: 11) {
            Avatar(name: call.contactName, phone: call.phone, size: 39)
            VStack(alignment: .leading, spacing: 3) {
                Text(call.contactName).font(.subheadline.weight(.medium))
                Text(call.date.formatted(date: .omitted, time: .shortened)).font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
            Image(systemName: call.direction == "missed" ? "phone.down.left" : "phone.arrow.down.left")
                .font(.subheadline.weight(.medium))
                .foregroundStyle(call.direction == "missed" ? Color.red : Color.green)
        }
        .padding(11)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

private struct CompactMessageRow: View {
    let conversation: PhoneConversation
    var onOpen: () -> Void
    var body: some View {
        Button(action: onOpen) {
            HStack(spacing: 11) {
                Avatar(name: conversation.contactName, phone: conversation.phone, size: 39)
                VStack(alignment: .leading, spacing: 3) {
                    Text(conversation.contactName).font(.subheadline.weight(.medium)).foregroundStyle(.primary)
                    Text(conversation.latestMessage?.text ?? "").font(.caption).foregroundStyle(.secondary).lineLimit(1)
                }
                Spacer()
                Image(systemName: "chevron.right").font(.caption.weight(.semibold)).foregroundStyle(.tertiary)
            }
            .padding(11)
            .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(.plain)
    }
}

private struct Avatar: View {
    @ObservedObject private var photos = ContactPhotoStore.shared
    let name: String
    var phone: String? = nil
    var size: CGFloat = 44
    private var initials: String {
        let parts = name.split(separator: " ")
        return String(parts.prefix(2).compactMap(\.first))
    }
    private var color: Color {
        let palette: [Color] = [.blue, .purple, .orange, .teal, .pink, .indigo]
        let index = abs(name.unicodeScalars.reduce(0) { $0 + Int($1.value) }) % palette.count
        return palette[index]
    }
    var body: some View {
        if let image = photos.image(for: phone) {
            Image(uiImage: image)
                .resizable()
                .scaledToFill()
                .frame(width: size, height: size)
                .clipShape(Circle())
                .accessibilityHidden(true)
        } else {
            Text(initials.isEmpty ? "?" : initials)
                .font(.system(size: size * 0.31, weight: .semibold, design: .rounded))
                .foregroundStyle(color)
                .frame(width: size, height: size)
                .background(color.opacity(0.14), in: Circle())
                .accessibilityHidden(true)
        }
    }
}

private func durationText(_ seconds: Int) -> String {
    let minutes = seconds / 60
    let remaining = seconds % 60
    return minutes > 0 ? "\(minutes):\(String(format: "%02d", remaining))" : "0:\(String(format: "%02d", remaining))"
}

#Preview {
    ContentView()
}
