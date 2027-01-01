import SwiftUI

@main struct AmbientSoundsApp: App {
    @StateObject private var playback = Playback()
    @Environment(\.scenePhase) private var scenePhase
    var body: some Scene {
        WindowGroup { Cockpit(playback:playback).preferredColorScheme(.dark)
            .onChange(of:scenePhase) { phase in if phase == .active { playback.checkTimer() } } }
    }
}

struct Cockpit: View {
    @ObservedObject var playback: Playback
    @Environment(\.dynamicTypeSize) private var textSize
    @Environment(\.horizontalSizeClass) private var widthClass
    @State private var category: SoundCategory?
    @State private var showingSources = false
    @State private var showingChanges = false
    private let background = Color(red:0.071,green:0.075,blue:0.082)
    private let panel = Color(red:0.115,green:0.122,blue:0.133)
    private let accent = Color(red:1,green:0.42,blue:0.46)
    var body: some View {
        ScrollView {
            VStack(spacing:12) {
                HStack(alignment:.center) {
                    Text("Ambient Sounds").font(.title2.weight(.semibold)).accessibilityAddTraits(.isHeader)
                    Spacer()
                    Button { playback.toggleFavorite() } label: { Image(systemName:playback.favorite == playback.selected ? "star.fill" : "star").font(.title2).foregroundStyle(accent).frame(minWidth:48,minHeight:48) }
                    .buttonStyle(.plain).background(panel,in:RoundedRectangle(cornerRadius:12)).overlay { RoundedRectangle(cornerRadius:12).strokeBorder(.white.opacity(0.2)) }
                    .accessibilityLabel(playback.favorite == playback.selected ? "Remove current favorite" : (playback.favorite == nil ? "Pin current sound as favorite" : "Replace favorite with current sound"))
                    .accessibilityIdentifier("favorite.toggle")
                }
                if let favorite = playback.favorite {
                    Button { playback.select(favorite) } label: { HStack { Image(systemName:"star.fill").foregroundStyle(accent); Text("Favorite · \(favorite.title)").font(.subheadline.weight(.semibold)); Spacer() }.padding(12).frame(maxWidth:.infinity,minHeight:48).contentShape(Rectangle()) }
                    .buttonStyle(.plain).panel(panel).disabled(playback.preparing).accessibilityIdentifier("favorite.select")
                }
                if widthClass == .regular && !textSize.isAccessibilitySize {
                    HStack(alignment:.top,spacing:12) { VStack(spacing:12) { hero; library }; levels }
                } else { hero; library; levels }
                VStack(alignment:.leading,spacing:6) {
                    heading("Sleep timer")
                    Picker("Sleep timer",selection:$playback.minutes) { Text("Off").tag(0); ForEach([15,30,60,120],id:\.self) { Text("\($0) minutes").tag($0) } }
                        .pickerStyle(.menu).tint(.white).frame(minHeight:48,alignment:.leading).accessibilityIdentifier("timer")
                }.frame(maxWidth:.infinity,alignment:.leading).padding(12).panel(panel)
                VStack(alignment:.leading,spacing:8) {
                    heading("Interruptions")
                    Toggle("Mix with other audio",isOn:$playback.mix).tint(accent).frame(minHeight:48).accessibilityIdentifier("mix")
                    Text("Applies on the next Play. If audio is interrupted or headphones disconnect, sound stops; tap Play to resume.").font(.footnote).foregroundStyle(.secondary)
                }.padding(12).panel(panel)
                VStack(alignment:.leading,spacing:6) {
                    heading("About")
                    Button("Sound sources & privacy") { showingSources = true }.foregroundStyle(accent).frame(minHeight:48)
                    Button("What's new") { showingChanges = true }.foregroundStyle(accent).frame(minHeight:48)
                        .accessibilityIdentifier("whatsNew")
                }.frame(maxWidth:.infinity,alignment:.leading).padding(12).panel(panel)
                Text("Listen at a comfortable volume. External warnings may be harder to hear.").font(.footnote).foregroundStyle(.secondary).frame(maxWidth:.infinity,alignment:.leading)
            }.frame(maxWidth:740).padding(16).frame(maxWidth:.infinity)
        }.background(background.ignoresSafeArea()).foregroundStyle(.white)
        .sheet(item:$category) { group in
            NavigationStack {
                List(group.sounds) { sound in
                    Button { playback.select(sound); category = nil } label: {
                        HStack(alignment:.center,spacing:12) {
                            Image(systemName:playback.selected == sound ? "largecircle.fill.circle" : "circle").foregroundStyle(accent)
                            VStack(alignment:.leading,spacing:4) { Text(sound.title).font(.headline); Text(sound.detail).font(.caption).foregroundStyle(.secondary) }; Spacer()
                        }.frame(maxWidth:.infinity,minHeight:48).contentShape(Rectangle())
                    }.buttonStyle(.plain).accessibilityIdentifier("sound.\(sound.rawValue)").accessibilityAddTraits(playback.selected == sound ? .isSelected : [])
                    .disabled(playback.preparing)
                }.scrollContentBackground(.hidden).background(background).navigationTitle("\(group.rawValue) sounds")
                    .toolbar { ToolbarItem(placement:.cancellationAction) { Button("Close") { category = nil }.tint(accent) } }
            }.preferredColorScheme(.dark)
        }
        .sheet(isPresented:$showingChanges) {
            NavigationStack {
                ChangeNotesView().navigationTitle("What's new").toolbar {
                    ToolbarItem(placement:.cancellationAction) { Button("Close") { showingChanges=false }.tint(accent) }
                }
            }.preferredColorScheme(.dark)
        }
        .sheet(isPresented:$showingSources) {
            NavigationStack { ScrollView {
                VStack(alignment:.leading,spacing:16) {
                    Text("737 cabin").font(.headline); Text("Christopher C. Courter, 737 Plane Flight (passenger cabin), Freesound 447825. CC0 1.0. 210-second edited loop.")
                    Text("A320 cabin").font(.headline); Text("Kinoton, Airliner, Jet, Interior Ambience, Idle in flight, Freesound 438972. CC0 1.0. 240-second edited loop.")
                    Text("Rail and noise").font(.headline); Text("Original continuously generated nonmusical textures, not recordings of trains.")
                    Text("Privacy").font(.headline); Text("App settings and one favorite are stored locally. No account, analytics, ads, microphone, streaming or arbitrary media imports. System audio and backup behavior are controlled by iOS.")
                }.frame(maxWidth:520,alignment:.leading).padding(20)
            }.navigationTitle("Sources & privacy").toolbar { ToolbarItem(placement:.cancellationAction) { Button("Close") { showingSources=false }.tint(accent) } } }.preferredColorScheme(.dark)
        }
    }
    private var hero: some View {
        VStack(spacing:12) {
            Text(playback.selected.title).font(.title2.weight(.semibold)).multilineTextAlignment(.center).accessibilityIdentifier("selected.sound")
            Button { playback.togglePlayback() } label: {
                Label(playback.playing || playback.preparing ? "Stop" : "Play",systemImage:playback.playing || playback.preparing ? "stop.fill" : "play.fill")
                    .font(.title3.weight(.semibold)).padding(.horizontal,24).frame(minHeight:60)
                    .foregroundStyle(.white).background(playback.playing || playback.preparing ? panel : Color(red:0.58,green:0.07,blue:0.13),in:Capsule())
                    .overlay { Capsule().strokeBorder(accent,lineWidth:1.5) }
            }.buttonStyle(.plain).accessibilityLabel(playback.playing || playback.preparing ? "Stop" : "Play").accessibilityIdentifier("transport")
            HStack { Circle().fill(playback.playing ? accent : Color.secondary).frame(width:7,height:7).accessibilityHidden(true); Text(playback.status).font(.subheadline).multilineTextAlignment(.center).accessibilityIdentifier("playback.status") }
            if playback.remaining > 0 { Text(String(format:"Stops in %d:%02d",playback.remaining/60,playback.remaining%60)).font(.footnote.monospacedDigit()).foregroundStyle(accent).accessibilityIdentifier("timer.remaining") }
        }.frame(maxWidth:.infinity).padding(16).panel(panel)
    }
    private var library: some View {
        VStack(alignment:.leading,spacing:8) {
            heading("Sound library")
            LazyVGrid(columns:Array(repeating:GridItem(.flexible(),spacing:8),count:textSize.isAccessibilitySize ? 1 : 3),spacing:8) {
                ForEach(SoundCategory.allCases) { group in
                    Button { category=group } label: { VStack(spacing:6) { Image(systemName:group.icon).font(.title2); Text(group.rawValue).font(.subheadline.weight(.semibold)) }.frame(maxWidth:.infinity,minHeight:64).padding(4) }
                    .buttonStyle(.plain).foregroundStyle(group.sounds.contains(playback.selected) ? accent : .white)
                    .overlay { RoundedRectangle(cornerRadius:12).strokeBorder(group.sounds.contains(playback.selected) ? accent : .white.opacity(0.25),lineWidth:1.5) }
                    .accessibilityIdentifier("category.\(group.id)").disabled(playback.preparing)
                }
            }
        }.padding(12).panel(panel)
    }
    private var levels: some View {
        VStack(alignment:.leading,spacing:8) {
            heading("Sound levels")
            HStack { Text("Volume"); Spacer(); Text("\(Int(playback.volume*100))%").monospacedDigit() }
            Slider(value:$playback.volume,in:0...1,step:0.01).tint(accent).frame(minHeight:48).accessibilityLabel("Volume").accessibilityIdentifier("volume")
            HStack { Text("Bass"); Spacer(); Text(String(format:"+%.1f dB",playback.bass)).monospacedDigit() }
            Slider(value:$playback.bass,in:0...4,step:0.1).tint(accent).frame(minHeight:48).accessibilityLabel("Bass").accessibilityIdentifier("bass")
        }.font(.subheadline).padding(12).panel(panel)
    }
    private func heading(_ text:String) -> some View { Text(text.uppercased()).font(.caption.weight(.medium)).tracking(1).foregroundStyle(.secondary).accessibilityAddTraits(.isHeader) }
}
private extension View { func panel(_ color:Color) -> some View { background(color,in:RoundedRectangle(cornerRadius:16)).overlay { RoundedRectangle(cornerRadius:16).strokeBorder(.white.opacity(0.16)) } } }

/// Bounded, bundled public notes only; no file import, personal data or network.
struct ChangeCatalog: Decodable {
    struct Release: Decodable, Identifiable {
        let version: String
        let date: String
        let changes: [Change]
        var id: String { version }
    }
    struct Change: Decodable {
        let kind: String
        let platforms: [String]
        let text: String
    }
    let schema: Int
    let releases: [Release]

    static func load(bundle: Bundle = .main) throws -> [Release] {
        guard let url=bundle.url(forResource:"changelog",withExtension:"json"),
              let version=bundle.object(forInfoDictionaryKey:"CFBundleShortVersionString") as? String else {
            throw CocoaError(.fileNoSuchFile)
        }
        let file=try FileHandle(forReadingFrom:url)
        defer { try? file.close() }
        guard let bytes=try file.read(upToCount:65537),bytes.count<=65536 else {
            throw CocoaError(.fileReadCorruptFile)
        }
        let catalog=try JSONDecoder().decode(ChangeCatalog.self,from:bytes)
        guard catalog.schema==1,(1...100).contains(catalog.releases.count),
              catalog.releases.first?.version==version,
              Set(catalog.releases.map(\.version)).count==catalog.releases.count,
              catalog.releases.allSatisfy({ (1...40).contains($0.changes.count) }) else {
            throw CocoaError(.fileReadCorruptFile)
        }
        return catalog.releases.compactMap { release in
            let changes=release.changes.filter { $0.platforms.contains("ios") }
            return changes.isEmpty ? nil : Release(version:release.version,date:release.date,changes:changes)
        }
    }
}

private struct ChangeNotesView: View {
    private let releases=(try? ChangeCatalog.load()) ?? []
    var body: some View {
        List {
            Section {
                Text("Changes in this iPhone source build. Works offline. No signed iPhone release is provided.")
            }
            if releases.isEmpty {
                Text("The bundled changelog is unavailable or has no iPhone entries in this build.")
            }
            ForEach(releases) { release in
                Section {
                    ForEach(Array(release.changes.enumerated()),id:\.offset) { _, change in
                        Text("\(change.kind) · \(change.text)")
                    }
                } header: {
                    Text("\(release.version) · \(release.date)").accessibilityIdentifier("changelog.version."+release.version)
                }
            }
            Section { Text("Dates record changes, not publication times.").font(.footnote) }
        }.navigationTitle("What's new")
    }
}
