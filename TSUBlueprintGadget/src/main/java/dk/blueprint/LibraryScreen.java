package dk.blueprint;

import static dk.blueprint.UiFrame.tr;

import dk.blueprint.PanelLayout.Page;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import org.lwjgl.glfw.GLFW;

import java.util.UUID;

/** Сеанс клиентского экрана. Координирует навигацию, диалоги и запросы к серверу. */
final class LibraryScreen extends Screen implements LibraryTree.Events, PreviewPanel.Events {
    private final UiFrame ui = new UiFrame(Minecraft.getInstance().font);
    private final PreviewSelection selection = new PreviewSelection(this::feedback);
    private AreaEditor area;

    @Override
    public void editArea() {
        setFocused(null);
        area = new AreaEditor(ui, selection, previewPanel.layer(), this::excavate);
        ui.clear();
    }

    private boolean excavate() {
        return mode.handheld() && selection.excavates(com.direwolf20.buildinggadgets2.util.GadgetNBT
                .getPasteReplace(minecraft.player.getItemInHand(mode.hand())));
    }

    private void leaveArea() {
        if (!area.changed()) closeArea();
        else {
            pendingNavigation = this::closeArea;
            dialog = "exitDraft";
            ui.clear();
        }
    }

    private void closeArea() {
        area = null;
        ui.clear();
    }
    private final PreviewPanel previewPanel = new PreviewPanel(ui, selection, this);
    private final MaterialPanel stock = new MaterialPanel(ui, selection);
    private final LibraryDialogs dialogs =
            new LibraryDialogs(ui, this::dialogAction, name -> dialog = name, this::dismiss);
    private final Screen previous;
    private final UUID token;
    private final LibraryTree tree;
    private final LibraryTree.View view;
    private final LibraryMode mode;
    private final String source;
    private int panelLeft, panelTop, panelRight, panelBottom, previewLeft, previewRight, drag;
    private Page page = Page.LIBRARY;
    private PanelLayout panels;

    private void switchPage(Page next) {
        page = next;
        drag = 0;
        setFocused(null);
        ui.clear();
    }

    @Override
    public void work() {
        switchPage(Page.MODEL);
    }

    private String dialog = "", moving = "", query = "";
    private EditBox search, input;
    private long lastClick, errorUntil;
    private boolean importing;
    private final ListTag templates;
    private EditBox codeField;
    private int codeRequest;
    private int meView;
    private final TemplatePanel sources;
    private String conflictName = "";
    private String templateId = "", templateName = "";
    private String error = "error", shareText = "";
    private boolean fromCode;
    private FolderPanel bundle;
    private String failedModel = "";
    private String failedBlock = "";
    private boolean localLoot;

    private void reset() {
        previewPanel.reset();
    }

    private void clearModel() {
        area = null;
        meView = 0;
        stock.requester(null);
        selection.clearModel();
        previewPanel.closeLayers();
    }

    private void feedback(String reason) {
        error = reason;
        errorUntil = reason.isEmpty() ? 0 : System.currentTimeMillis() + 2500;
    }

    private void preview(CompoundTag data) {
        area = null;
        reset();
        stock.resetScroll();
        meView = data.getInt("meView");
        stock.requester(meView == 0 ? null : this::requestMaterial);
        selection.load(data, minecraft.player, mode.handheld() && !importing);
        BlueprintLog.debug("preview blocks={} cells={} import={}", selection.size(),
                data.getCompound("data").getIntArray("statelist").length, importing);
    }

    @Override
    public void manage() {
        dialog = "context";
    }

    @Override
    public void newFolder() {
        edit("folder");
    }

    static void receive(CompoundTag data) {
        if (data.hasUUID(CatalogSync.OP)) {
            ClientKeys.sync(data);
            return;
        }
        var mc = Minecraft.getInstance();
        if (data.hasUUID(TerrainFill.OP)) {
            if (mc.screen instanceof TerrainScreen terrain) terrain.receiveTerrain(data);
            return;
        }
        if (data.getBoolean("open")) {
            var screen = new LibraryScreen(mc.screen, data);
            mc.setScreen(screen);
            screen.send("page");
        } else if (mc.screen instanceof LibraryScreen screen
                && screen.token.equals(data.getUUID("token"))) {
            screen.acceptResponse(data);
        }
    }

    private void acceptResponse(CompoundTag data) {
        if (data.getBoolean("close")) {
            if (data.contains("imported")) {
                view.parent = data.getString("parent");
                view.id = data.getString("imported");
                view.page = data.getInt("page");
                view.scroll = 0;
            }
            minecraft.setScreen(previous);
            if (data.contains("exported") && minecraft.player != null)
                minecraft.player.displayClientMessage(
                        Component.translatable("bp.exported", data.getString("exported")), true);
        } else if (data.getBoolean("error")) {
            failedModel = data.getString("failedModel");
            failedBlock = data.getString("failedBlock");
            error = data.contains("reason") ? data.getString("reason") : "error";
            BlueprintLog.debug("library error={} block={}", error, failedBlock);
            errorUntil = System.currentTimeMillis() + 3000;
        } else if (data.contains("autoMe")) {
            stock.autoMe = data.getBoolean("autoMe");
        } else if (data.contains("meResult")) {
            if (data.getInt("meResult") != meView) return;
            if (data.contains("stock")) selection.updateStock(data.getCompound("stock"));
            String notice = data.getString("notice");
            if (notice.equals("meGone")) stock.requester(null);
            stock.receipt(data);
            if (notice.equals("meGone")) feedback(notice);
        } else if (data.contains("savedFolder")) {
            clearModel();
            view.id = "";
            showTemplates(false);
            tree.anchor(data.getString("savedFolder"), 0);
            navigate(data.getString("savedFolder"), 0, 0);
        } else if (data.contains("bundle")) {
            if (!importing || data.getInt("request") != codeRequest) return;
            errorUntil = 0;
            clearModel();
            fromCode = true;
            bundle = new FolderPanel(data, this::chooseFolderModel);
            templateId = templateName = "";
            if (!bundle.selected.isEmpty()) chooseFolderModel(bundle.selected.nextSetBit(0));
        } else if (data.hasUUID("ticket")) {
            if (bundle != null && bundle.ticket.equals(data.getUUID("ticket"))
                    && bundle.index == data.getInt("index")) preview(data);
        } else if (data.contains("code") || data.contains("folderCode")) {
            shareText = data.contains("folderCode")
                    ? new String(data.getByteArray("folderCode"), java.nio.charset.StandardCharsets.US_ASCII)
                    : data.getString("code");
            localLoot = data.getBoolean("localLoot");
            BlueprintLog.debug("received export chars={} folder={}", shareText.length(), data.contains("folderCode"));
            dialog = "share";
        } else if (data.contains("pending")) {
            // Ответ на предыдущую вставку не должен менять уже выбранный предмет.
            if (!importing || data.getInt("request") != codeRequest) return;
            errorUntil = 0;
            fromCode = true;
            bundle = null;
            templateId = data.getString("pending");
            templateName = data.getString("name");
            if (panels.compact()) work();
            preview(data);
        } else if (data.contains("conflict")) {
            conflictName = data.getString("conflict");
            dialog = "conflict";
        } else if (data.contains("rows")) {
            tree.receive(data);
            if (!importing && !view.id.isEmpty() && selection.empty() && !folder()) send("preview");
        } else if (data.contains("preview")
                && data.getString("preview").equals(importing ? templateId : view.id))
            preview(data);
    }

    private LibraryScreen(Screen previous, CompoundTag data) {
        super(Component.translatable("item.blueprint_gadget.blueprint_gadget"));
        this.previous = previous;
        token = data.getUUID("token");
        String active = data.getString("active");
        tree = new LibraryTree(ui, data.getUUID("library"), active, this);
        view = tree.view;
        mode = LibraryMode.fromId(data.getInt("mode"));
        if (data.contains("autoMe")) {
            stock.autoMe = data.getBoolean("autoMe");
            stock.toggleAutoMe = () -> send("autoMe");
        }
        templates = data.getList("templates", Tag.TAG_COMPOUND);
        sources =
                new TemplatePanel(
                        ui,
                        templates,
                        () -> showTemplates(false),
                        this::pasteCode,
                        this::chooseTemplate);
        source = data.getString("source").strip();

        if (mode == LibraryMode.WRITE_TEMPLATE || view.id.isEmpty()) view.id = active;
        reset();
    }

    private void requestMaterial(String resource) {
        if (meView == 0 || !moving.isEmpty() || !dialog.isEmpty()) return;
        var req = new CompoundTag();
        req.putUUID("token", token);
        req.putString("op", "me");
        req.putInt("meView", meView);
        req.putString("resource", resource);
        selection.writeFilter(req);
        PacketDistributor.sendToServer(new Blueprint.Request(req));
    }

    private void chooseFolderModel(int index) {
        clearModel();
        bundle.index = index;
        send("folderPreview");
    }

    private void uploadFolder(String text) {
        int id = ++codeRequest;
        for (int offset = 0; offset < text.length(); offset += FolderCode.PART) {
            var part = new CompoundTag();
            int end = Math.min(text.length(), offset + FolderCode.PART);
            part.putUUID("token", token);
            part.putString("op", end == text.length() ? "pasteFolder" : "folderPart");
            part.putInt("request", id);
            part.putInt("offset", offset);
            part.putString("code", text.substring(offset, end));
            PacketDistributor.sendToServer(new Blueprint.Request(part));
        }
    }

    private void send(String op) {
        BlueprintLog.debug("library request={}", op);
        var req = new CompoundTag();
        req.putUUID("token", token);
        req.putString("op", op);
        if (selection.edited() && FilterRequest.supports(op)) selection.writeFilter(req);
        if (op.equals("folderPreview") || op.equals("saveFolder")) {
            if (bundle == null) return;
            req.putUUID("ticket", bundle.ticket);
            req.putInt("index", bundle.index);
            if (op.equals("saveFolder")) req.putIntArray("selected", bundle.selected.stream().toArray());
        }
        if (op.equals("paste")) {
            String text = codeField.getValue().strip();
            if (text.startsWith(FolderCode.PREFIX) && FolderCode.accepts(text)) {
                uploadFolder(text);
                return;
            }
            if (!ShareCode.looksLike(text)) {
                BlueprintLog.debug("invalid import chars={}", text.length());
                error = "badCode";
                errorUntil = System.currentTimeMillis() + 3500;
                return;
            }
            req.putInt("request", ++codeRequest);
            req.putString("code", text);
        }
        req.putString("parent", view.parent);
        req.putString("id", importing ? templateId : op.equals("move") ? moving : view.id);
        tree.writePage(req);
        req.putString("q", query);
        req.putString("name", input.getValue());
        PacketDistributor.sendToServer(new Blueprint.Request(req));
    }

    private void layout() {
        panelLeft = width / 20;
        panelRight = width - panelLeft;
        panelTop = height / 20;
        panelBottom = height - panelTop;
        int width = panelRight - panelLeft;
        if (width >= 390 && page == Page.MATERIALS) page = Page.MODEL;
        panels = PanelLayout.calculate(width, page, view.collapsed, view.left, view.right);
        previewLeft = panelLeft + panels.library();
        previewRight = panelRight - panels.materials();
        if (panels.compact()) panelTop += 20;
    }

    @Override
    protected void init() {
        layout();
        String draft = input == null ? "" : input.getValue();
        boolean editing = input != null && input.isVisible();
        search =
                addWidget(
                        new EditBox(
                                font,
                                panelLeft + 8,
                                panelTop + 34,
                                Math.max(32, previewLeft - panelLeft - 16),
                                10,
                                Component.translatable("bp.search")));
        search.setBordered(false);
        search.setMaxLength(128);
        search.setVisible(!importing);
        search.setHint(Component.translatable("bp.search"));
        search.setValue(query);
        search.setResponder(
                q -> {
                    query = q;
                    view.page = view.scroll = 0;
                    send("page");
                });
        String previousCode = codeField == null ? "" : codeField.getValue();
        codeField =
                addWidget(
                        new EditBox(
                                font,
                                panelLeft + 7,
                                panelTop + 34,
                                Math.max(32, previewLeft - panelLeft - 66),
                                10,
                                Component.translatable("bp.codeHint")));
        codeField.setBordered(false);
        codeField.setHint(Component.translatable("bp.codeHint"));
        codeField.setMaxLength(ShareCode.MAX + 1);
        codeField.setVisible(importing);
        codeField.setValue(previousCode);
        codeField.setResponder(
                value -> {
                    codeRequest++;
                    bundle = null;
                    if (fromCode) {
                        templateId = templateName = "";
                        fromCode = false;
                        clearModel();
                    }
                });
        input =
                addWidget(
                        new EditBox(
                                font, width / 2 - 102, height / 2 - 9, 204, 16, Component.empty()));
        input.setMaxLength(128);
        input.setValue(draft);
        input.setVisible(editing);
        if (editing) setFocused(input);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (!dialog.isEmpty()) {
            dismiss();
            return;
        }
        if (!moving.isEmpty()) {
            moving = "";
            return;
        }
        if (area != null) {
            if (!area.back()) leaveArea();
            return;
        }
        if (panels.tabs() && page == Page.MATERIALS) {
            work();
            return;
        }
        if (importing) {
            showTemplates(false);
            return;
        }
        if (selection.edited()) {
            pendingNavigation = this::finishClose;
            dialog = "exitDraft";
            setFocused(null);
            ui.clear();
            return;
        }
        finishClose();
    }

    private void finishClose() {
        send("close");
        minecraft.setScreen(previous);
    }

    private Runnable pendingNavigation;

    private boolean confirmDiscard(Runnable next) {
        if (!selection.edited()) return false;
        pendingNavigation = next;
        dialog = "discard";
        ui.clear();
        return true;
    }

    private void dismiss() {
        ui.clear();
        ui.resetFocus();
        pendingNavigation = null;
        dialog = "";
        input.setVisible(false);
        setFocused(null);
    }

    private void edit(String action) {
        dialog = action;
        input.setValue(
                switch (action) {
                    case "rename" -> current().getString("name");
                    case "loadAs" -> Catalog.valid(importName()) ? importName() : "";
                    default -> "";
                });
        input.setHighlightPos(0);
        input.setVisible(true);
        setFocused(input);
    }

    private CompoundTag current() {
        return tree.current();
    }

    private boolean folder() {
        return current().getBoolean("folder");
    }

    @Override
    public void navigate(String parent, int filter, int index) {
        if (confirmDiscard(() -> navigate(parent, filter, index))) return;
        view.parent = parent;
        tree.filter(filter);
        view.page = index;
        view.scroll = 0;
        view.id = "";
        clearModel();
        if (!query.isEmpty() && index == 0) search.setValue("");
        else send("page");
    }

    @Override
    public void choose(CompoundTag row, boolean context, int offset) {
        String id = row.getString("id");
        long now = System.currentTimeMillis();
        boolean twice = !context && view.id.equals(id) && now - lastClick < 300;
        lastClick = now;
        if (!context && row.getBoolean("folder")) {
            tree.anchor(id, offset);
            navigate(row.getBoolean("open") ? row.getString("parent") : id, 0, 0);
            return;
        }
        boolean same = view.id.equals(id) && selection.loaded();
        if (!same && confirmDiscard(() -> choose(row, context, offset))) return;
        view.id = id;
        if (twice && mode != LibraryMode.READ_TEMPLATE && moving.isEmpty()) {
            send("select");
            return;
        }
        if (!same) {
            clearModel();
            if (!folder()) send("preview");
        }
        if (context && moving.isEmpty()) dialog = "context";
        else if (panels.compact() && !folder() && moving.isEmpty()) work();
    }

    private void pasteCode() {
        pasteText(minecraft.keyboardHandler.getClipboard().strip());
    }

    void pasteText(String text) {
        if (text.startsWith(FolderCode.PREFIX) && text.length() > FolderCode.MAX) {
            feedback("folderLimit");
            return;
        }
        if (!FolderCode.accepts(text)) {
            failedModel = "";
            error = "badCode";
            errorUntil = System.currentTimeMillis() + 3500;
            return;
        }
        if (text.startsWith(FolderCode.PREFIX)) {
            // Keep the large clipboard string out of EditBox font measurement.
            bundle = null;
            clearModel();
            templateId = templateName = "";
            codeField.setValue(FolderCode.PREFIX + "… " + text.length());
            codeField.moveCursorToStart(false);
            uploadFolder(text);
            return;
        }
        codeField.setValue(text);
        codeField.moveCursorToStart(false);
        send("paste");
    }

    @Override
    public void cancelMove() {
        moving = "";
    }

    @Override
    public void loadAs() {
        edit("loadAs");
    }

    @Override
    public void saveFilter() {
        dialog = "saveFilter";
    }

    @Override
    public void showTemplates(boolean show) {
        if (confirmDiscard(() -> showTemplates(show))) return;
        dismiss();
        codeRequest++;
        bundle = null;
        codeField.setVisible(show);
        codeField.setValue("");
        importing = show;
        switchPage(Page.LIBRARY);
        fromCode = false;
        setFocused(null);
        search.setVisible(!show);
        sources.reset();
        templateId = templateName = "";
        clearModel();
        lastClick = 0;
        if (show && !templates.isEmpty() && (templates.size() == 1
                || GadgetCopy.SOURCE.equals(templates.getCompound(0).getString("id"))))
            chooseTemplate(templates.getCompound(0));
        if (!show && !view.id.isEmpty() && !folder()) send("preview");
    }

    private String importName() {
        return importing ? templateName : source;
    }

    private void chooseTemplate(CompoundTag row) {
        fromCode = false;
        codeRequest++;
        errorUntil = 0;
        templateId = row.getString("id");
        templateName = row.getString("name");
        clearModel();
        send("templatePreview");
        if (panels.compact()) work();
    }

    @Override
    public void render(GuiGraphics g, int cursorX, int cursorY, float delta) {
        ui.begin(cursorX, cursorY, dialog.isEmpty());
        if (area != null) {
            area.draw(g, width, height, this::leaveArea, () -> {
                previewPanel.layer(area.layer());
                closeArea();
            });
            if (!dialog.isEmpty())
                dialogs.draw(g, delta, dialog, current(), mode.handheld(), shareText, localLoot, input, conflictName, tree.folderTitle());
            tooltip(g, cursorX, cursorY);
            return;
        }
        layout();
        g.fill(0, 0, width, height, 0x9906111a);
        g.fill(panelLeft - 1, panelTop - 1, panelRight + 1, panelBottom + 1, 0xff648397);
        g.fill(panelLeft, panelTop, panelRight, panelBottom, 0xff162736);
        search.setVisible(!importing && panels.library() > 0);
        codeField.setVisible(importing && panels.library() > 0);
        if (panels.compact()) compactNavigation(g);
        boolean wideTree = !panels.compact() && panels.library() > 0 && moving.isEmpty();
        boolean importWork = wideTree && importing && selection.loaded();
        boolean compactImport = panels.compact() && !importing && moving.isEmpty() && mode.handheld();
        int treeBottom = importWork || compactImport ? panelBottom - 19 : panelBottom;
        g.fill(previewLeft, panelTop, previewRight, panelBottom, 0xff101923);
        if (panels.library() > 0 && importing)
            sources.draw(
                    g,
                    delta,
                    codeField,
                    panelLeft,
                    panelTop,
                    previewLeft,
                    treeBottom,
                    tree.folderTitle(),
                    fromCode,
                    templateId, bundle, () -> send("saveFolder"));
        else if (panels.library() > 0)
            tree.draw(
                    g,
                    delta,
                    search,
                    panelLeft,
                    panelTop,
                    previewLeft,
                    treeBottom,
                    !current().isEmpty() && moving.isEmpty(), wideTree);
        if (compactImport && panels.library() > 0)
            ui.button(g, panelLeft + 3, panelBottom - 19, panels.library() - 6,
                    tr("startImport"), () -> showTemplates(true));
        if (importWork)
            ui.button(g, panelLeft + 3, panelBottom - 19, panels.library() - 6,
                    tr("work") + " ›", this::work);
        if (panels.model() > 0) drawPreview(g);
        if (panels.materials() > 0)
            stock.draw(g, previewRight, panelRight, panelTop, panelBottom,
                    bundle == null && mode != LibraryMode.READ_TEMPLATE && moving.isEmpty(), this::work);
        if (!panels.compact() && panels.library() > 0) divider(g, previewLeft);
        if (panels.materials() > 0 && panels.model() > 0) divider(g, previewRight);
        drawOverlay(g, cursorX, cursorY, delta);
    }

    private void divider(GuiGraphics g, int x) {
        int y = (panelTop + panelBottom) / 2;
        boolean hover = Math.abs(ui.mouseX - x) < 3 && ui.mouseY >= panelTop && ui.mouseY < panelBottom;
        g.fill(x - 1, panelTop, x, panelBottom, hover ? 0xff75d6ff : 0xff38566d);
        for (int d = -5; d <= 5; d += 5)
            g.fill(x - 1, y + d, x + 1, y + d + 2, 0xffaac7dd);
        if (hover) ui.tip = tr("resizePanels");
    }

    private void compactNavigation(GuiGraphics g) {
        int n = panels.tabs() ? 3 : 2;
        int w = (panelRight - panelLeft) / n;
        for (int i = 0; i < n; i++) {
            Page target = Page.values()[i];
            String key = switch (target) {
                case LIBRARY -> importing ? "sources" : "library";
                case MODEL -> "model";
                case MATERIALS -> "materials";
            };
            ui.button(g, panelLeft + w * i + 1, panelTop - 19, w - 2, tr(key),
                    () -> switchPage(target), page == target);
        }
    }

    private void drawPreview(GuiGraphics g) {
        int left = previewLeft + 5, right = previewRight - 5, y = panelTop + 4;
        g.fill(previewLeft, panelTop, previewRight, panelTop + 26, 0xff1f3547);
        g.fill(previewLeft, panelTop + 25, previewRight, panelTop + 26, 0xff38566d);
        if (panels.library() == 0 && !panels.compact()) {
            String label = "‹ " + tr(importing ? "sources" : "library");
            int width = font.width(label) + 22;
            ui.tab(g, left, y, width, label, PanelIcon.FOLDER, false, () -> switchPage(Page.LIBRARY));
            left += width + 5;
        }
        if (!panels.tabs()) {
            right -= 19;
            PanelIcon.PANEL.button(ui, g, right, y + 1, 19, () -> view.collapsed = !view.collapsed);
            ui.hint(right, y, 19, tr(view.collapsed ? "showMaterials" : "hideMaterials"));
            right -= 4;
        }
        if (!moving.isEmpty()) right = headerCommand(g, right, y, "cancelMove", this::cancelMove);
        else if (bundle != null)
            right = headerCommand(g, right, y, "cancel", () -> showTemplates(false));
        else if (mode == LibraryMode.READ_TEMPLATE || importing && !templateId.isEmpty())
            right = headerCommand(g, right, y, "loadAs", this::loadAs);
        else if (mode.handheld() && (!importing || panels.library() == 0))
            right = headerCommand(g, right, y, importing ? "cancel" : "startImport", () -> showTemplates(!importing));
        String name =
                bundle != null ? bundle.title() : importing && templateId.isEmpty()
                        ? tr("startImport")
                        : importing || mode == LibraryMode.READ_TEMPLATE
                                ? TemplatePanel.label(importName())
                                : current().getString("name");
        g.drawString(font, ui.fit(name, right - left), left, y + 5, 0xfff0f7ff);
        ui.hint(left, y, right - left, name);
        previewPanel.draw(g, previewLeft, previewRight, panelTop, panelBottom, excavate(),
                bundle == null && mode.handheld() && moving.isEmpty(), bundle != null);
        if (bundle == null) drawAction(g);
        else if (bundle.canSave() && panels.library() == 0)
            ui.button(g, left, panelBottom - 21, previewRight - left - 5, bundle.action(), () -> send("saveFolder"), true);
    }

    private int headerCommand(GuiGraphics g, int right, int y, String key, Runnable action) {
        String label = tr(key);
        int width = font.width(label) + 10;
        ui.button(g, right - width, y + 1, width, label, action);
        return right - width - 5;
    }

    private void drawAction(GuiGraphics g) {
        String action =
                importing
                        ? "import"
                        : !moving.isEmpty()
                                ? "move"
                                : mode == LibraryMode.READ_TEMPLATE
                                        ? "load"
                                        : mode == LibraryMode.WRITE_TEMPLATE ? "save" : "select";
        if ((importing && templateId.isEmpty()) || (action.equals("select") && !selection.loaded())) {
            g.drawCenteredString(
                    font,
                    ui.fit(tr(importing ? "importPrompt" : "pick"), previewRight - previewLeft - 6),
                    (previewLeft + previewRight) / 2,
                    (panelTop + panelBottom) / 2 + 9,
                    0xffa4c6de);
        } else {
            int y = panelBottom - 21;
            int x = previewLeft + 5;
            g.fill(previewLeft, y - 4, previewRight, y - 3, 0xff38566d);
            String label = tr(action);
            if (action.equals("select") && selection.edited() && previewRight - x > 228) label = tr("useWorking");
            int w = Math.min(previewRight - x - 5, font.width(label) + 16);
            int right = previewRight - w - 5;
            if (selection.edited() && action.equals("select")) {
                String save = tr(selection.transformed() ? "saveAs" : "saveFilter");
                if (font.width(save) + 12 > right - x) save = tr("saveShort");
                int saveWidth = Math.min(right - x - 4, font.width(save) + 10);
                ui.hint(x, y, saveWidth, tr(selection.transformed() ? "saveCopyHint" : "saveVersionHint"));
                ui.button(g, x, y, saveWidth, save,
                        selection.transformed() ? () -> edit("variant") : this::saveFilter);
            } else if (selection.loaded()) {
                String status = tr("previewLabel") + " · " + selection.size() + " " + tr("blockUnit");
                g.drawString(font, ui.fit(status, right - x - 5), x, y + 4, 0xffb2c9dc);
            }
            if (action.equals("select")) ui.hint(right, y, w, tr("useHint"));
            ui.button(g, right, y, w, label,
                    () -> {
                        if (!moving.isEmpty()) {
                            send("move");
                            moving = "";
                        } else if (importing || mode == LibraryMode.READ_TEMPLATE) {
                            if (Catalog.valid(importName())) send("load");
                            else edit("loadAs");
                        } else if (!view.id.isEmpty() && !folder()) send("select");
                    }, true);
        }
    }

    private void drawOverlay(GuiGraphics g, int cursorX, int cursorY, float delta) {
        if (!dialog.isEmpty())
            dialogs.draw(g, delta, dialog, current(), mode.handheld(), shareText, localLoot, input, conflictName, tree.folderTitle());
        if (System.currentTimeMillis() < errorUntil) {
            String detail = switch (error) {
                case "badCode" -> failedModel;
                case "unsupportedBlock" -> failedBlock;
                default -> "";
            };
            String message = ui.fit(detail.isEmpty() ? tr(error) : detail + " · " + tr(error),
                    panelRight - panelLeft - 8);
            int half = font.width(message) / 2 + 4;
            g.pose().pushPose();
            g.pose().translate(0, 0, 580);
            g.fill(
                    width / 2 - half,
                    panelBottom - 34,
                    width / 2 + half,
                    panelBottom - 20,
                    0xff361b21);
            g.drawCenteredString(font, message, width / 2, panelBottom - 31, 0xffff9877);
            g.pose().popPose();
        }
        tooltip(g, cursorX, cursorY);
    }

    private void tooltip(GuiGraphics g, int cursorX, int cursorY) {
        ui.highlight(g, focusScope());
        if (ui.showTip())
            g.renderComponentTooltip(
                    font,
                    ui.tip.lines().flatMap(line -> ui.wrap(line, Math.min(256, width - 36), 4).stream())
                            .<Component>map(Component::literal).toList(),
                    cursorX,
                    cursorY);
    }

    @Override
    public boolean mouseClicked(double cursorX, double cursorY, int key) {
        return click(cursorX, cursorY, key, hasAltDown());
    }

    boolean click(double cursorX, double cursorY, int key, boolean alt) {
        ui.resetFocus();
        if (key < 0 || key > 2 || !dialog.isEmpty() && key != 0) return true;
        if (area != null && dialog.isEmpty()) {
            for (var region : ui.regions)
                if (region.hit(cursorX, cursorY)) {
                    if (key == 0) region.click().run();
                    return true;
                }
            area.click(cursorX, cursorY, key);
            return true;
        }
        if (key == 0 && dialog.isEmpty() && !panels.compact() && panels.library() > 0
                && cursorY >= panelTop && Math.abs(cursorX - previewLeft) < 3) {
            drag = 1;
            return true;
        }
        if (key == 0 && dialog.isEmpty() && panels.materials() > 0 && panels.model() > 0
                && cursorY >= panelTop && Math.abs(cursorX - previewRight) < 3) {
            drag = 2;
            return true;
        }
        if (key == 2 && dialog.isEmpty()) {
            if (panels.materials() > 0 && stock.middle(cursorX, cursorY)) return true;
            return false;
        }
        if (key == 0 && bundle == null && alt && dialog.isEmpty() && moving.isEmpty()
                && ui.pivotAt(cursorX, cursorY)) return true;
        for (var region : ui.regions)
            if (region.hit(cursorX, cursorY)) {
                ui.mouseX = (int) cursorX;
                setFocused(null);
                (key == 1 ? region.right() : region.click()).run();
                return true;
            }
        if (!dialog.isEmpty() && !input.isVisible()) return true;
        return super.mouseClicked(cursorX, cursorY, key);
    }

    @Override
    public boolean mouseReleased(double cursorX, double cursorY, int key) {
        if (area != null) { area.release(); return true; }
        drag = 0;
        return super.mouseReleased(cursorX, cursorY, key);
    }

    @Override
    public boolean mouseDragged(double cursorX, double cursorY, int key, double dx, double dy) {
        if (!dialog.isEmpty()) return super.mouseDragged(cursorX, cursorY, key, dx, dy);
        if (area != null) { area.drag(cursorX, cursorY, key, dx, dy); return true; }
        if (drag == 1)
            view.left = Math.clamp((cursorX - panelLeft) / (panelRight - panelLeft), .18, .38);
        else if (drag == 2)
            view.right = Math.clamp((panelRight - cursorX) / (panelRight - panelLeft), .18, .38);
        else if (cursorX > previewLeft && cursorX < previewRight) {
            previewPanel.drag(key, dx, dy);
        } else return super.mouseDragged(cursorX, cursorY, key, dx, dy);
        return true;
    }

    @Override
    public boolean mouseScrolled(double cursorX, double cursorY, double dx, double dy) {
        if (!dialog.isEmpty()) return true;
        if (area != null) { area.zoom(cursorX, cursorY, dy); return true; }
        if (cursorX < panelLeft || cursorX >= panelRight || cursorY < panelTop || cursorY >= panelBottom) return false;
        if (cursorX < previewLeft && bundle != null) bundle.scroll(dy);
        else if (cursorX < previewLeft && importing) sources.scroll(dy);
        else if (cursorX < previewLeft) tree.scroll(dy);
        else if (cursorX >= previewRight) stock.scroll(dy);
        else previewPanel.zoom(cursorX, cursorY, dy, previewLeft, previewRight);
        return true;
    }

    private void dialogAction(String action) {
        switch (action) {
            case "exitDraft" -> {
                Runnable next = pendingNavigation;
                dismiss();
                next.run();
            }
            case "discard" -> {
                Runnable next = pendingNavigation;
                dismiss();
                clearModel();
                next.run();
            }
            case "variant", "rename", "loadAs" -> edit(action);
            case "confirmName" -> confirmName();
            case "move" -> {
                moving = view.id;
                switchPage(Page.LIBRARY);
                dismiss();
            }
            case "copyCode" -> {
                minecraft.keyboardHandler.setClipboard(shareText);
                dismiss();
                onClose();
                minecraft.player.displayClientMessage(Component.translatable("bp.copied"), true);
            }
            case "delete" -> {
                send(action);
                view.id = "";
                clearModel();
                dismiss();
            }
            case "shareFolder", "share", "star", "overwrite", "export", "replace", "duplicate" -> {
                send(action);
                dismiss();
            }
            default -> throw new IllegalArgumentException(action);
        }
    }

    private void confirmName() {
        if (!Catalog.valid(input.getValue().strip())) return;
        send(dialog);
        dismiss();
    }

    String focusScope() {
        if (!dialog.isEmpty()) return dialog;
        if (area != null) return area.paletteOpen() ? "palette" : "area";
        return page + "/" + importing + "/" + view.id;
    }

    @Override public boolean charTyped(char c, int mods) {
        return area != null ? area.typing(c, mods) : super.charTyped(c, mods);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_TAB) {
            var field = !dialog.isEmpty() ? input : area != null ? null : importing ? codeField : search;
            boolean visible = field != null && field.isVisible();
            if (ui.step((mods & GLFW.GLFW_MOD_SHIFT) != 0, visible)) setFocused(null);
            else if (visible) setFocused(field);
            return true;
        }
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_SPACE)
                && ui.activate(focusScope())) return true;
        if (!dialog.isEmpty() && key == GLFW.GLFW_KEY_ESCAPE) {
            dismiss();
            return true;
        }
        if (area != null && dialog.isEmpty()) {
            if (area.searchKey(key, scan, mods)) return true;
            if (key == GLFW.GLFW_KEY_ESCAPE && !area.back()) leaveArea();
            else if (key == GLFW.GLFW_KEY_Z && hasControlDown()) area.undo();
            return true;
        }
        if (key == GLFW.GLFW_KEY_Z
                && hasControlDown()
                && dialog.isEmpty()
                && !search.isFocused()
                && !codeField.isFocused()
                && selection.undo()) {
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (importing && dialog.isEmpty()) {
            if (Screen.isPaste(key)) {
                pasteCode();
                return true;
            }
            if (codeField.isFocused() && codeField.getValue().startsWith(FolderCode.PREFIX + "…")
                    && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) return true;
            if (codeField.isFocused()
                    && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
                send("paste");
                return true;
            }
        }
        if (input.isVisible() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            confirmName();
            return true;
        }
        if (!importing
                && moving.isEmpty()
                && dialog.isEmpty()
                && !search.isFocused()
                && !current().isEmpty()) {
            if (key == GLFW.GLFW_KEY_F2) {
                edit("rename");
                return true;
            }
            if (key == GLFW.GLFW_KEY_DELETE) {
                dialog = "confirm";
                return true;
            }
        }
        return super.keyPressed(key, scan, mods);
    }
}
