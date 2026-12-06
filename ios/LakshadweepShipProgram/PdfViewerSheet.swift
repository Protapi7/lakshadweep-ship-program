import SwiftUI
import PDFKit

struct PdfKitView: UIViewRepresentable {
    let url: URL

    func makeUIView(context: Context) -> PDFView {
        let view = PDFView()
        view.autoScales = true
        view.displayMode = .singlePageContinuous
        view.displayDirection = .vertical
        view.document = PDFDocument(url: url)
        return view
    }

    func updateUIView(_ uiView: PDFView, context: Context) {
        if uiView.document?.documentURL != url {
            uiView.document = PDFDocument(url: url)
        }
    }
}

struct PdfViewerSheet: View {
    @Environment(\.dismiss) private var dismiss
    let doc: SavedPdfDoc
    let pdfURL: URL
    @State private var showRawText = false

    var body: some View {
        NavigationStack {
            Group {
                if showRawText {
                    ScrollView {
                        Text(doc.extractedText.isEmpty ? "No selectable text found in this PDF." : doc.extractedText)
                            .font(.system(.caption, design: .monospaced))
                            .textSelection(.enabled)
                            .padding()
                    }
                } else {
                    PdfKitView(url: pdfURL)
                }
            }
            .navigationTitle(doc.fileName)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button(showRawText ? "View PDF" : "View Text") {
                        showRawText.toggle()
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Done") { dismiss() }
                }
            }
        }
    }
}
