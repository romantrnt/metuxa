#include "main_window.hpp"
#include "../../src/common/peer_label.hpp"
#include <glib.h>
#include <algorithm>
#include <chrono>
#include <iomanip>
#include <sstream>
#include <sys/wait.h>

using namespace metuxa::control;
namespace {
constexpr const char* sources[] = {"portal", "window", "mutter", "test"};
const char* css = R"css(
  .metuxa-version { font-size: 12px; font-weight: 400; color: alpha(@theme_fg_color, 0.60); }
  .about-brand { font-size: 36px; font-weight: 800; letter-spacing: -1px; }
  .app-menu { padding: 6px; }
  .app-menu button { padding: 10px 14px; border-radius: 8px; }
  .metuxa-brand { font-size: 24px; font-weight: 800; letter-spacing: -1px; }
  .session-panel { background-color: alpha(@theme_fg_color, 0.045); border-radius: 16px; padding: 16px; }
  .session-title { font-size: 1.5em; font-weight: 700; }
  .session-detail { color: alpha(@theme_fg_color, 0.72); }
  .section-title { font-size: 1.08em; font-weight: 700; }
  .setting-group { border: 1px solid alpha(@theme_fg_color, 0.12); border-radius: 12px; }
  .setting-row { padding: 12px 16px; }
  .setting-detail { font-size: 0.9em; color: alpha(@theme_fg_color, 0.72); }
  .status-badge { border-radius: 8px; padding: 5px 10px; font-size: 0.86em; font-weight: 700; }
  .idle { background: alpha(@theme_fg_color, 0.08); }
  .busy { background: alpha(#d99f28, 0.18); color: @theme_fg_color; }
  .ready { background: alpha(#39996b, 0.18); color: @theme_fg_color; }
  .error { background: alpha(#df5862, 0.18); color: @theme_fg_color; }
  .primary-action { padding: 12px 24px; border-radius: 10px; font-weight: 700; }
  .pair-number { font-family: monospace; font-size: 1em; }
  .comparison { font-family: monospace; font-size: 1.9em; font-weight: 700; }
  .notice { border-radius: 9px; padding: 10px 14px; background: alpha(#7a5ce6, 0.1); }
  .log-view { font-family: monospace; font-size: 12px; }
  .permission-note { border-left: 3px solid #7a5ce6; padding: 6px 12px; }
)css";
void spin(Gtk::SpinButton& widget, int low, int high, int step, int digits = 5) {
    widget.set_range(low, high); widget.set_increments(step, step * 5);
    widget.set_numeric(true); widget.set_width_chars(digits);
}
bool hex_string(const std::string& value, std::size_t size) {
    return value.size() == size && std::all_of(value.begin(), value.end(), [](unsigned char c) { return std::isxdigit(c); });
}
std::string timestamp() {
    auto now = std::chrono::system_clock::to_time_t(std::chrono::system_clock::now());
    std::tm tm{}; localtime_r(&now, &tm);
    std::ostringstream out; out << std::put_time(&tm, "%H:%M:%S"); return out.str();
}
}
MainWindow::MainWindow() {
    std::string warning;
    settings_ = load_settings(settings_path(), warning);
    preferences_ = load_preferences(preferences_path());
    dialogs_cancel_ = Gio::Cancellable::create();
    system_appearance_ = std::make_unique<SystemAppearance>([this] {
        if (preferences_.theme == "system") apply_theme();
    });
    build_ui(); build_preferences(); build_about(); build_pcvr(); load_widgets(); apply_preferences();
    if (preferences_.remember_window) set_default_size(preferences_.window_width, preferences_.window_height);
    if (!warning.empty()) append_log(warning);
    server_.on_log = [this](const auto& line) { append_log(line); };
    server_.on_event = [this](const auto& line) { on_event(line); };
    server_.on_exit = [this](int status, bool requested) { on_exit(status, requested); };
    signal_close_request().connect(sigc::mem_fun(*this, &MainWindow::close_requested), false);
    clear_security(); update_actions(); schedule_update_check();
}
MainWindow::~MainWindow() {
    system_appearance_.reset();
    log_timer_.disconnect(); save_timer_.disconnect(); startup_timer_.disconnect(); dialogs_cancel_->cancel();
    update_timer_.disconnect(); update_poll_.disconnect(); pairing_timer_.disconnect();
    if (update_job_) update_job_->cancel = true;
    if (update_thread_.joinable()) update_thread_.join();
    if (update_job_ && !update_job_->staging.empty() && update_job_->staging != staged_update_) discard_staged_appimage_update(update_job_->staging);
    if (!staged_update_.empty()) discard_staged_appimage_update(staged_update_);
    // The supervisor is declared before widgets and will outlive them. Remove
    // all widget callbacks now, then its destructor stops and reaps the child.
    server_.on_log = {}; server_.on_event = {}; server_.on_exit = {};
}
Gtk::Label& MainWindow::label(const std::string& text, const std::string& style) {
    auto* l = Gtk::make_managed<Gtk::Label>(text);
    l->set_xalign(0); l->set_wrap(true); l->set_wrap_mode(Pango::WrapMode::WORD_CHAR); l->set_hexpand(true);
    if (!style.empty()) l->add_css_class(style);
    return *l;
}
Gtk::Box& MainWindow::section(const std::string& title) {
    auto* box = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 8);
    box->append(label(title, "section-title")); return *box;
}
Gtk::Widget& MainWindow::row(const std::string& title, const std::string& detail, Gtk::Widget& control,
                             Gtk::Label* live_detail) {
    auto* box = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::HORIZONTAL, 18);
    box->add_css_class("setting-row");
    auto* text = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 4);
    auto& caption = label(title);
    text->set_hexpand(true); text->append(caption);
    if (live_detail) {
        live_detail->set_xalign(0); live_detail->set_wrap(true);
        live_detail->add_css_class("setting-detail"); text->append(*live_detail);
    } else if (!detail.empty()) text->append(label(detail, "setting-detail"));
    if (title.starts_with('_')) {
        caption.set_use_underline(true);
        caption.set_mnemonic_widget(control);
        gtk_accessible_update_relation(GTK_ACCESSIBLE(control.gobj()),
            GTK_ACCESSIBLE_RELATION_LABELLED_BY, caption.gobj(), nullptr,
            GTK_ACCESSIBLE_RELATION_DESCRIBED_BY, text->get_last_child()->gobj(), nullptr, -1);
    }
    control.set_valign(Gtk::Align::CENTER); control.set_halign(Gtk::Align::END);
    box->append(*text); box->append(control); return *box;
}
void MainWindow::build_ui() {
    set_title("metuxa 🐧"); set_default_size(780, 850); set_size_request(620, 620);
    set_icon_name("dev.metuxa.Control");
    auto provider = Gtk::CssProvider::create(); provider->load_from_data(css);
    Gtk::StyleProvider::add_provider_for_display(Gdk::Display::get_default(), provider, GTK_STYLE_PROVIDER_PRIORITY_APPLICATION);
    auto* brand = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::HORIZONTAL, 9);
    auto* name = Gtk::make_managed<Gtk::Label>("metuxa"); name->add_css_class("metuxa-brand");
    auto* version = Gtk::make_managed<Gtk::Label>(METUXA_VERSION); version->add_css_class("metuxa-version");
    version->set_valign(Gtk::Align::CENTER); brand->append(*name); brand->append(*version);
    header_.pack_start(*brand); header_.set_show_title_buttons(true);
    auto* context = Gtk::make_managed<Gtk::Label>("Server"); context->add_css_class("dim-label"); header_.set_title_widget(*context);
    menu_button_.set_icon_name("view-more-symbolic"); menu_button_.set_tooltip_text("Main menu");
    gtk_accessible_update_property(GTK_ACCESSIBLE(menu_button_.gobj()), GTK_ACCESSIBLE_PROPERTY_LABEL, "Main menu", -1);
    menu_button_.set_popover(menu_popover_); header_.pack_end(menu_button_);
    auto* menu = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 2); menu->add_css_class("app-menu");
    for (auto* button : {&preferences_button_, &pcvr_button_, &about_button_, &diagnostics_button_}) {
        button->add_css_class("flat"); button->set_halign(Gtk::Align::FILL); menu->append(*button);
    }
    menu_popover_.set_child(*menu);
    preferences_button_.signal_clicked().connect([this] { menu_popover_.popdown(); open_preferences(); });
    pcvr_button_.signal_clicked().connect([this] { menu_popover_.popdown(); open_pcvr(); });
    about_button_.signal_clicked().connect([this] { menu_popover_.popdown(); open_about(); });
    diagnostics_button_.signal_clicked().connect([this] { menu_popover_.popdown(); save_diagnostics(); });
    set_titlebar(header_);
    auto* root = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 12);
    root->set_margin(18);
    auto* hero = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 12); hero->add_css_class("session-panel");
    auto* top = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::HORIZONTAL, 12);
    auto* titles = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 6); titles->set_hexpand(true);
    status_title_.set_xalign(0); status_title_.set_wrap(true); status_title_.add_css_class("session-title");
    status_detail_.set_xalign(0); status_detail_.set_wrap(true); status_detail_.set_max_width_chars(54); status_detail_.add_css_class("session-detail");
    titles->append(status_title_); titles->append(status_detail_); top->append(*titles);
    start_button_.add_css_class("primary-action"); start_button_.set_valign(Gtk::Align::CENTER);
    start_button_.signal_clicked().connect([this] { if (server_.running()) stop_server(); else start_server(); });
    top->append(start_button_); hero->append(*top);
    auto* state = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::HORIZONTAL, 10);
    status_badge_.add_css_class("status-badge"); status_badge_.set_halign(Gtk::Align::START); state->append(status_badge_);
    state->append(label("Encrypted sharing. Microphone off.", "setting-detail")); hero->append(*state);
    live_input_label_.set_xalign(0); live_input_label_.set_hexpand(true); live_input_label_.set_wrap(true);
    live_input_.set_valign(Gtk::Align::CENTER);
    live_input_box_.append(live_input_label_); live_input_box_.append(live_input_); hero->append(live_input_box_);
    live_input_.property_active().signal_changed().connect([this] {
        if (live_switch_update_ || !server_.running()) return;
        if (server_.set_input(live_input_.get_active())) {
            record_event(live_input_.get_active() ? "Remote input enable requested" : "Remote input blocked by user");
            live_input_label_.set_text(live_input_.get_active() ? "Enabling remote control…" : "Blocking remote control…");
        }
    });
    root->append(*hero);
    notice_.set_xalign(0); notice_.set_wrap(true); notice_.add_css_class("notice"); notice_.set_visible(false); root->append(notice_);
    switcher_.set_stack(stack_); switcher_.set_halign(Gtk::Align::CENTER); root->append(switcher_);
    // Long diagnostics in a hidden tab must not resize Connect during pairing.
    stack_.set_vexpand(true); stack_.set_vhomogeneous(false); stack_.set_transition_type(Gtk::StackTransitionType::NONE);
    connection_scroll_.set_policy(Gtk::PolicyType::NEVER, Gtk::PolicyType::AUTOMATIC);
    auto* connect = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 0);
    connect->set_margin_end(8);
    connect->append(settings_box_); connect->append(pairing_box_);
    connection_scroll_.set_child(*connect);
    stack_.add(connection_scroll_, "stream", "Connect");
    auto& connection = section("Connection");
    auto* routes = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 0); routes->add_css_class("setting-group");
    transport_.set_model(Gtk::StringList::create({"Local network", "USB cable", "Private VPN"}));
    routes->append(row("_Connect via", "", transport_, &route_detail_));
    routes->append(row("_Remember headsets", "Reconnect without pairing again. Required for USB and VPN.", remember_));
    create_identity_.set_halign(Gtk::Align::START);
    create_identity_.set_margin(10);
    create_identity_.signal_clicked().connect([this] {
        if (server_.running() || !settings_.remember) return;
        const auto directory = std::string(g_get_user_config_dir()) + "/metuxa/trust-v2";
        request_new_identity_ = !g_file_test(directory.c_str(), G_FILE_TEST_EXISTS);
        update_connection();
    });
    routes->append(create_identity_);
    routes->append(row("_Local discovery", "Find this PC over LAN or USB. Pairing is still required.", discovery_));
    connection.append(*routes); settings_box_.append(connection);
    remember_.property_active().signal_changed().connect([this] {
        if (loading_ || server_.running()) return;
        const auto directory = std::string(g_get_user_config_dir()) + "/metuxa/trust-v2";
        request_new_identity_ = remember_.get_active() && !g_file_test(directory.c_str(), G_FILE_TEST_EXISTS);
        settings_changed();
    });
    auto& capture = section("What to share");
    auto* capture_group = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 0); capture_group->add_css_class("setting-group");
    source_.set_model(Gtk::StringList::create({"Screen + virtual screens", "One application window", "GNOME virtual desktop", "Test pattern (no capture)"}));
    capture_group->append(row("Capture source", "Your desktop asks what may be shared.", source_));
    spin(monitors_, 1, 3, 1, 2); capture_group->append(row("Screens", "Screen 1 is chosen in the portal; extras are virtual.", monitors_));
    capture.append(*capture_group);
    source_detail_.set_xalign(0); source_detail_.set_wrap(true); source_detail_.add_css_class("setting-detail"); capture.append(source_detail_);
    settings_box_.append(capture);
    auto& permissions = section("Sound & control");
    auto* permissions_group = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 0); permissions_group->add_css_class("setting-group");
    permissions_group->append(row("Share system sound", "Desktop output only. The microphone is never requested.", audio_));
    permissions_group->append(row("Allow remote control", "Permit headset pointer and keyboard input for this session.", input_));
    permissions.append(*permissions_group);
    permissions.append(label("View-only is the default. You can also disable pointer forwarding in the Quest launcher. Remote input pauses when metuxa loses focus.", "permission-note"));
    settings_box_.append(permissions);
    auto& quality = section("Picture quality");
    auto* quality_group = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 0); quality_group->add_css_class("setting-group");
    profile_.set_model(Gtk::StringList::create({"Balanced · 72 fps / 8 Mbps", "Sharper · 72 fps / 16 Mbps", "Smoother · 90 fps / 12 Mbps", "Custom"}));
    quality_group->append(row("Quality profile", "Bitrate is a ceiling and adapts to network conditions.", profile_));
    quality.append(*quality_group); settings_box_.append(quality);
    auto* advanced = Gtk::make_managed<Gtk::Expander>("Advanced settings");
    auto* advanced_box = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 0); advanced_box->add_css_class("setting-group");
    codec_.set_model(Gtk::StringList::create({"HEVC (recommended)", "H.264"})); advanced_box->append(row("Codec preference", "Software fallback may use H.264.", codec_));
    spin(fps_, 24, 120, 1); advanced_box->append(row("Frame rate", "24 to 120 frames per second", fps_));
    spin(bitrate_, 1000, 80000, 1000, 7); advanced_box->append(row("Maximum bitrate", "1,000 to 80,000 kbps per screen", bitrate_));
    auto* dimensions = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::HORIZONTAL, 6);
    spin(width_, 640, 3840, 2); spin(height_, 480, 2160, 2);
    dimensions->append(width_); dimensions->append(label("×")); dimensions->append(height_);
    advanced_box->append(row("Virtual-screen size", "Physical screens and windows keep their captured size.", *dimensions));
    advanced_box->append(row("Prefer hardware encoding", "Try supported GPU encoders before CPU fallback.", hardware_));
    spin(port_, 1024, 65530, 1); advanced_box->append(row("Base connection port", "Each additional screen uses the next port.", port_));
    advanced->set_child(*advanced_box); settings_box_.append(*advanced);
    auto* reset = Gtk::make_managed<Gtk::Button>("Restore safe defaults"); reset->set_halign(Gtk::Align::START); reset->add_css_class("flat");
    reset->signal_clicked().connect([this] { settings_ = {}; load_widgets(); settings_changed(); }); settings_box_.append(*reset);
    // Share setup and pairing live on one page. Screen selection may take a
    // while; do not offer a pairing window before the server is listening.
    pairing_box_.append(pair_request_box_); pairing_box_.append(pair_setup_);
    auto* pairing = &pair_setup_;
    pc_id_.set_xalign(0); pc_id_.add_css_class("pair-number"); pairing->append(pc_id_);
    pair_open_button_.set_halign(Gtk::Align::START); pair_open_button_.add_css_class("primary-action"); pairing->append(pair_open_button_);
    pair_route_.set_xalign(0); pair_route_.set_wrap(true);
    pair_status_.set_xalign(0); pair_status_.set_wrap(true); pairing->append(pair_status_); pairing->append(pair_route_);
    pair_open_button_.signal_clicked().connect([this] {
        if (!listener_ready_ || pin_.empty() || !pairing_id_.empty() || !server_.running() || server_.stopping()) return;
        if (!server_.pairing_command(pairing_open_ ? "PAIR_CLOSE" : "PAIR_OPEN")) pair_status_.set_text("Could not contact the server. Stop it and try again.");
    });
    pair_request_box_.add_css_class("session-panel");
    pair_heading_.set_xalign(0); pair_heading_.set_wrap(true); pair_heading_.add_css_class("section-title");
    pair_request_box_.append(pair_heading_);
    pair_digits_.add_css_class("comparison"); pair_request_box_.append(pair_digits_);
    pair_peer_.set_wrap(true); pair_peer_.set_wrap_mode(Pango::WrapMode::WORD_CHAR); pair_request_box_.append(pair_peer_);
    pair_request_box_.append(label("Check every digit on Quest. Reject unexpected requests."));
    pair_request_box_.append(pair_compared_);
    auto* decisions = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::HORIZONTAL, 10);
    decisions->append(pair_reject_); decisions->append(pair_accept_); pair_accept_.add_css_class("suggested-action");
    pair_request_box_.append(*decisions); pair_request_box_.set_visible(false);
    pair_compared_.signal_toggled().connect([this] { pair_accept_.set_sensitive(pair_compared_.get_active() && !pairing_id_.empty()); });
    pair_accept_.signal_clicked().connect([this] {
        if (pairing_id_.empty() || !pair_compared_.get_active() || std::chrono::steady_clock::now() >= pairing_deadline_) return;
        if (server_.pairing_command("PAIR_ACCEPT " + pairing_id_)) {
            pair_accept_.set_sensitive(false); pair_reject_.set_sensitive(false); pair_compared_.set_sensitive(false);
            pair_heading_.set_text("Waiting for the server to confirm…");
        } else {
            pair_accept_.set_sensitive(false); pair_compared_.set_sensitive(false);
            pair_heading_.set_text("Could not confirm. Stop sharing and try again.");
        }
    });
    pair_reject_.signal_clicked().connect([this] {
        if (!pairing_id_.empty()) server_.pairing_command("PAIR_REJECT " + pairing_id_);
        reset_pairing_request(); pair_status_.set_text("Pairing rejected.");
    });
    trusted_box_.set_visible(false); pairing->append(trusted_box_);
    auto* manual = Gtk::make_managed<Gtk::Expander>("Manual pairing details"); legacy_pairing_ = manual;
    auto* manual_box = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 14);
    auto* address = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 8);
    address->set_margin_top(8); endpoints_.set_xalign(0); endpoints_.set_wrap(true); endpoints_.set_wrap_mode(Pango::WrapMode::CHAR); endpoints_.set_selectable(true); address->append(endpoints_);
    copy_endpoint_.set_halign(Gtk::Align::START); address->append(copy_endpoint_);
    address_details_.set_child(*address); pairing->append(address_details_);
    auto& identity = section("TLS fingerprint · SHA-256"); fingerprint_.set_xalign(0); fingerprint_.set_wrap(true); fingerprint_.set_wrap_mode(Pango::WrapMode::CHAR);
    fingerprint_.set_max_width_chars(64); fingerprint_.set_selectable(true); fingerprint_.add_css_class("pair-number"); identity.append(fingerprint_);
    copy_pin_.set_halign(Gtk::Align::START); identity.append(copy_pin_); manual_box->append(identity);
    auto& secret = section("Private pairing code");
    auto* secret_line = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::HORIZONTAL, 8);
    pairing_code_.set_editable(false); pairing_code_.set_visibility(false); pairing_code_.set_hexpand(true); pairing_code_.add_css_class("pair-number");
    secret_line->append(pairing_code_); secret_line->append(copy_code_); secret.append(*secret_line); secret.append(reveal_code_); manual_box->append(secret);
    pairing_hint_.set_xalign(0); pairing_hint_.set_wrap(true); pairing_hint_.add_css_class("permission-note"); manual_box->append(pairing_hint_);
    manual_box->append(label("Compare the entire fingerprint before entering the private code. Both change when the server restarts.", "setting-detail"));
    manual->set_child(*manual_box); pairing->append(*manual);
    pairing->append(label("Do not forward metuxa ports to the public internet.", "setting-detail"));
    copy_code_.signal_clicked().connect([this] { copy_text(code_, "Pairing code copied. Share it only with your headset."); });
    copy_pin_.signal_clicked().connect([this] { copy_text(pin_, "Fingerprint copied."); });
    copy_endpoint_.signal_clicked().connect([this] { copy_text(primary_endpoint_, "Computer address copied."); });
    reveal_code_.signal_toggled().connect([this] { pairing_code_.set_visibility(reveal_code_.get_active()); });
    auto* activity = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 14);
    activity->append(label("Session activity", "session-title"));
    stream_summary_.set_xalign(0); stream_summary_.set_wrap(true); stream_summary_.set_selectable(true);
    stream_summary_.set_wrap_mode(Pango::WrapMode::WORD_CHAR);
    auto* summary = Gtk::make_managed<Gtk::ScrolledWindow>();
    summary->set_policy(Gtk::PolicyType::NEVER, Gtk::PolicyType::AUTOMATIC);
    summary->set_propagate_natural_height(true); summary->set_max_content_height(132);
    summary->set_child(stream_summary_); activity->append(*summary);
    auto* log_actions = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::HORIZONTAL, 8);
    log_actions->append(label("Last 300 lines. Sensitive fields are hidden.", "setting-detail"));
    auto* clear = Gtk::make_managed<Gtk::Button>("Clear"); clear->add_css_class("flat");
    clear->signal_clicked().connect([this] { log_lines_.clear(); log_buffer_->set_text(""); }); log_actions->append(*clear); activity->append(*log_actions);
    log_buffer_ = Gtk::TextBuffer::create(); log_view_.set_buffer(log_buffer_); log_view_.set_editable(false); log_view_.set_cursor_visible(false);
    log_view_.set_wrap_mode(Gtk::WrapMode::WORD_CHAR); log_view_.add_css_class("log-view"); log_view_.set_top_margin(12); log_view_.set_bottom_margin(12); log_view_.set_left_margin(12); log_view_.set_right_margin(12);
    auto* log_scroll = Gtk::make_managed<Gtk::ScrolledWindow>(); log_scroll->set_vexpand(true); log_scroll->set_child(log_view_); log_scroll->set_min_content_height(64);
    activity->append(*log_scroll); activity->append(label("Saved diagnostics contain only settings and session state, not logs or credentials.", "setting-detail"));
    stack_.add(*activity, "activity", "Activity"); root->append(stack_); set_child(*root);
    source_.property_selected().signal_changed().connect([this] { if (!loading_) { update_source(); settings_changed(); } });
    profile_.property_selected().signal_changed().connect(sigc::mem_fun(*this, &MainWindow::apply_profile));
    transport_.property_selected().signal_changed().connect([this] { settings_changed(); });
    codec_.property_selected().signal_changed().connect([this] { settings_changed(); });
    for (auto* s : {&fps_, &bitrate_, &monitors_, &width_, &height_, &port_}) s->signal_value_changed().connect([this] { settings_changed(); });
    for (auto* s : {&audio_, &input_, &hardware_, &discovery_}) s->property_active().signal_changed().connect([this] { settings_changed(); });
}
void MainWindow::load_widgets() {
    loading_ = true;
    unsigned selected = 0; for (unsigned i = 0; i < 4; ++i) if (settings_.source == sources[i]) selected = i;
    transport_.set_selected(settings_.transport == "lan" ? 0u : settings_.transport == "usb" ? 1u : settings_.transport == "tunnel" ? 2u : GTK_INVALID_LIST_POSITION);
    source_.set_selected(selected); codec_.set_selected(settings_.codec == "h264" ? 1 : 0);
    fps_.set_value(settings_.fps); bitrate_.set_value(settings_.bitrate); monitors_.set_value(settings_.monitors);
    width_.set_value(settings_.width); height_.set_value(settings_.height); port_.set_value(settings_.port);
    audio_.set_active(settings_.audio); input_.set_active(settings_.remote_input);
    hardware_.set_active(settings_.hardware); discovery_.set_active(settings_.discovery); remember_.set_active(settings_.remember);
    unsigned profile = settings_.fps == 72 && settings_.bitrate == 8000 ? 0 : settings_.fps == 72 && settings_.bitrate == 16000 ? 1 : settings_.fps == 90 && settings_.bitrate == 12000 ? 2 : 3;
    profile_.set_selected(profile); loading_ = false; update_source(); update_connection(); update_stream_summary();
}
Settings MainWindow::read_widgets() const {
    Settings s;
    s.source = sources[std::min(source_.get_selected(), 3u)]; s.codec = codec_.get_selected() == 1 ? "h264" : "hevc";
    s.fps = fps_.get_value_as_int(); s.bitrate = bitrate_.get_value_as_int(); s.monitors = monitors_.get_value_as_int();
    s.width = width_.get_value_as_int(); s.height = height_.get_value_as_int(); s.port = port_.get_value_as_int();
    s.audio = audio_.get_active(); s.remote_input = input_.get_active(); s.hardware = hardware_.get_active(); s.discovery = discovery_.get_active(); s.remember = remember_.get_active();
    s.transport = transport_.get_selected() == 0 ? "lan" : transport_.get_selected() == 1 ? "usb" : transport_.get_selected() == 2 ? "tunnel" : "unavailable";
    s.normalize(); return s;
}
void MainWindow::settings_changed() {
    if (loading_ || server_.running()) return;
    settings_ = read_widgets();
    loading_ = true;
    unsigned profile = settings_.fps == 72 && settings_.bitrate == 8000 ? 0 : settings_.fps == 72 && settings_.bitrate == 16000 ? 1 : settings_.fps == 90 && settings_.bitrate == 12000 ? 2 : 3;
    profile_.set_selected(profile);
    width_.set_value(settings_.width); height_.set_value(settings_.height);
    loading_ = false;
    save_timer_.disconnect();
    save_timer_ = Glib::signal_timeout().connect([this] {
        std::string error; if (!save_settings(settings_path(), settings_, error)) { notice_.set_text(error); notice_.set_visible(true); }
        return false;
    }, 500);
    update_connection(); update_stream_summary();
}
void MainWindow::update_connection() {
    // One source of guidance for setup and pairing. Changing route must not
    // enable trust, remote input or a fallback interface on the user's behalf.
    const auto& route = settings_.transport;
    const bool requires_trust = route == "usb" || route == "tunnel";
    if (route == "lan") {
        route_detail_.set_text("Connect your PC and Quest to the same network.");
        pair_route_.set_text(settings_.discovery ?
            "On Quest, choose Local network and select this PC." :
            "Local discovery is off. On Quest, choose Enter a local address and use the PC address below.");
    } else if (route == "usb") {
        route_detail_.set_text("First choose USB cable on Quest and approve USB access. Then start sharing here.");
        pair_route_.set_text(settings_.discovery ?
            "On Quest, choose Connect to USB PC. Leave USB cable open while it searches." :
            "Local discovery is off. On Quest, choose USB cable, then USB address (optional).");
    } else if (route == "tunnel") {
        route_detail_.set_text("Connect both devices to the same private VPN first.");
        pair_route_.set_text("On Quest, choose Private VPN and use this PC’s private VPN address below.");
    } else {
        route_detail_.set_text("Choose a connection before starting.");
        pair_route_.set_text("Choose a connection before starting.");
    }
    const auto directory = std::string(g_get_user_config_dir()) + "/metuxa/trust-v2";
    const bool missing_identity = settings_.remember && !request_new_identity_ &&
            !g_file_test(directory.c_str(), G_FILE_TEST_EXISTS);
    create_identity_.set_visible(missing_identity);
    if (!server_.running()) {
        if (requires_trust && !settings_.remember) {
            set_status("Turn on Remember headsets", "Use the switch below to pair securely over USB or VPN.", "idle");
        } else if (missing_identity) {
            set_status("No saved PC identity", "Restore the original store, or set up a new identity and pair your headsets again.", "error");
        } else if (!requires_trust && route != "lan") {
            set_status("Choose a connection", "The saved connection is unavailable.", "error");
        } else {
            set_status("Ready to share", settings_.remember ?
                "Start sharing. New headsets need a one-time code comparison." :
                "Start sharing, then select Pair a headset for this session.", "idle");
        }
    }
    if (legacy_pairing_) legacy_pairing_->set_visible(route == "lan" && !settings_.remember);
    discovery_.set_sensitive(route == "lan" || route == "usb");
    update_controls();
}
void MainWindow::update_source() {
    unsigned i = source_.get_selected();
    static const char* descriptions[] = {
        "Choose a physical display in the system portal. Additional screens require virtual-monitor support from your desktop.",
        "Choose one application window in the system portal. Window sharing is view-only and support depends on your desktop.",
        "GNOME only: choose the first display, then create up to two virtual screens. Your compositor must support the Mutter backend.",
        "Synthetic moving pattern only. No desktop, system sound, microphone, or remote input is used."};
    source_detail_.set_text(descriptions[std::min(i, 3u)]);
    const bool window = i == 1, test = i == 3;
    loading_ = true;
    if (window) monitors_.set_value(1);
    if (window || test) input_.set_active(false);
    if (test) audio_.set_active(false);
    monitors_.set_sensitive(!window); input_.set_sensitive(!window && !test); audio_.set_sensitive(!test);
    width_.set_sensitive(!window); height_.set_sensitive(!window); loading_ = false;
}
void MainWindow::apply_profile() {
    if (loading_ || profile_.get_selected() > 2) return;
    loading_ = true;
    const auto p = profile_.get_selected(); fps_.set_value(p == 2 ? 90 : 72); bitrate_.set_value(p == 0 ? 8000 : p == 1 ? 16000 : 12000);
    loading_ = false; settings_changed();
}
void MainWindow::start_server() {
    if (server_.running() || (update_job_ && update_job_->action == 3)) return;
    settings_ = read_widgets();
    stack_.set_visible_child("stream");
    connection_scroll_.get_vadjustment()->set_value(0);
    const auto directory = std::string(g_get_user_config_dir()) + "/metuxa/trust-v2";
    if (settings_.remember && !request_new_identity_ && !g_file_test(directory.c_str(), G_FILE_TEST_EXISTS)) {
        update_connection();
        return;
    }
    if (settings_.transport != "lan" && settings_.transport != "usb" && settings_.transport != "tunnel") {
        set_status("Choose a connection", "The saved network path is unavailable. Select the intended connection explicitly.", "error");
        return;
    }
    if (settings_.transport != "lan" && !settings_.remember) {
        set_status("Pairing required", "In Connection, turn on Remember headsets for USB or VPN.", "error");
        return;
    }
    auto executable = resolve_server();
    if (executable.empty()) {
        set_status("Server not found", "Keep metuxa-server beside this app, or add it to your PATH.", "error");
        append_log("metuxa-server was not found. The old MetaShare executable is intentionally not used."); return;
    }
    std::string error;
    if (!save_settings(settings_path(), settings_, error)) { notice_.set_text(error); notice_.set_visible(true); }
    else notice_.set_visible(false);
    save_timer_.disconnect(); startup_timer_.disconnect(); clear_security();
    streams_.clear(); input_available_.clear(); input_active_.clear(); audio_active_.clear(); diagnostic_events_.clear(); had_error_ = false;
    session_error_.clear();
    initializing_identity_ = false;
    set_status("Starting…", "Waiting for screen access.", "busy");
    record_event("Starting");
    auto arguments = settings_.arguments(executable);
    if (settings_.transport != "lan")
        arguments.insert(arguments.end(), {settings_.transport == "usb" ? "--usb-interface" : "--tunnel-interface", "auto"});
    if (settings_.remember) {
        const bool initialize = request_new_identity_ && !g_file_test(directory.c_str(), G_FILE_TEST_EXISTS);
        initializing_identity_ = initialize;
        arguments.push_back(initialize ? "--create-device-store" : "--remember-devices");
        arguments.push_back(directory);
        request_new_identity_ = false;
    }
    if (!server_.start(arguments, error)) {
        initializing_identity_ = false;
        update_connection();
        set_status("Could not start", "Check Activity for details and verify the server build.", "error"); append_log(error); record_event("Launch failed"); update_actions(); return;
    }
    update_actions(); update_stream_summary();
    startup_timer_ = Glib::signal_timeout().connect([this] {
        if (server_.running() && !listener_ready_) {
            notice_.set_text("Still waiting. Check for a screen selection dialog or open Activity for details."); notice_.set_visible(true);
        }
        return false;
    }, 15000);
}
void MainWindow::stop_server() {
    if (!server_.running() || server_.stopping()) return;
    set_status("Stopping server…", "Closing capture, connections, and remote input.", "busy");
    server_.stop(); record_event("Stop requested"); update_actions();
}
void MainWindow::on_event(const std::string& line) {
    Event event; if (!parse_event(line, event)) { append_log("Ignored an invalid server status message."); return; }
    const auto type = event.get("type"), state = event.get("state");
    if (type == "trusted_begin" && settings_.remember) {
        while (auto* widget = trusted_box_.get_first_child()) trusted_box_.remove(*widget);
        trusted_box_.append(label("Remembered headsets", "section-title"));
        if (event.number("clients") == 0) trusted_box_.append(label("No headsets paired yet."));
        trusted_box_.set_visible(true); return;
    }
    if (type == "trusted_peer" && settings_.remember) {
        const auto id = event.get("id");
        if (!hex_string(id, 64)) return;
        auto* forget = Gtk::make_managed<Gtk::Button>("Forget");
        auto* entry = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::HORIZONTAL, 12);
        auto& name = label("Quest  " + id.substr(0, 4) + " " + id.substr(4, 4));
        name.set_hexpand(true); entry->append(name); entry->append(*forget); trusted_box_.append(*entry);
        forget->signal_clicked().connect([this, id, forget] {
            if (forget->get_label() == "Forget") {
                forget->set_label("Disconnect and forget"); return;
            }
            if (!server_.pairing_command("PAIR_REVOKE " + id)) pair_status_.set_text("Could not revoke access. Stop sharing.");
            else forget->set_sensitive(false);
        });
        return;
    }
    if (type == "revoke_failed") {
        pair_status_.set_text("Access change was not saved. Sharing stopped. Check your device store before restarting.");
        return;
    }
    if (type == "pairing_window") {
        pairing_open_ = event.number("open") == 1;
        pair_open_button_.set_label(pairing_open_ ? "Close pairing" : "Pair a headset");
        if (pairing_open_) {
            reset_pairing_request(); pairing_deadline_ = std::chrono::steady_clock::now() + std::chrono::seconds(std::clamp(event.number("expires_seconds"), 1, 60));
            pair_status_.set_text("Pairing is open. Compare the codes on both screens.");
        } else if (pairing_id_.empty()) pair_status_.set_text("Pairing is closed.");
        return;
    }
    if (type == "pairing_request") {
        const auto id = event.get("id"), digits = event.get("code"), peer = event.get("peer");
        if ((event.number("remember") == 1) != settings_.remember || !hex_string(id, 32) || digits.size() != 11 || digits[5] != ' ' ||
            digits.substr(0,5).find_first_not_of("0123456789") != std::string::npos || digits.substr(6).find_first_not_of("0123456789") != std::string::npos ||
            !metashare::net::valid_peer_label(peer)) {
            server_.pairing_command("PAIR_CLOSE"); reset_pairing_request(); return;
        }
        reset_pairing_request(); pairing_open_ = false; pairing_id_ = id;
        const auto lifetime = std::clamp(event.number("expires_seconds"), 1, 60);
        pairing_deadline_ = std::chrono::steady_clock::now() + std::chrono::seconds(lifetime);
        pair_digits_.set_text(digits); pair_peer_.set_text(settings_.remember ? "Remember this headset · " + peer : "Request from " + peer);
        // The code has its own Reject action. Do not offer conflicting setup
        // instructions or another pairing action while the user compares.
        pair_setup_.set_visible(false);
        pair_heading_.set_text("Compare the code (" + std::to_string(lifetime) + "s)");
        pair_request_box_.set_visible(true);
        stack_.set_visible_child("stream");
        connection_scroll_.get_vadjustment()->set_value(0);
        pairing_timer_ = Glib::signal_timeout().connect([this] {
            const auto remaining = std::chrono::ceil<std::chrono::seconds>(pairing_deadline_ - std::chrono::steady_clock::now()).count();
            if (remaining <= 0) { if (!pairing_id_.empty()) server_.pairing_command("PAIR_REJECT " + pairing_id_); reset_pairing_request(); pair_status_.set_text("Pairing expired. Open pairing to try again."); pair_open_button_.set_label("Pair a headset"); return false; }
            if (pair_compared_.get_sensitive())
                pair_heading_.set_text("Compare the code (" + std::to_string(remaining) + "s)");
            return true;
        }, 500);
        return;
    }
    if (type == "pairing_closed") {
        if (!pairing_id_.empty() && event.get("id") != pairing_id_) return;
        const auto reason = event.get("reason"); reset_pairing_request(); pairing_open_ = false; pair_open_button_.set_label("Pair a headset");
        if (settings_.remember) server_.pairing_command("PAIR_LIST");
        pair_status_.set_text(reason == "approved" ? "Headset approved. Connecting…" : reason == "rejected" ? "Pairing rejected." : reason == "expired" ? "Pairing expired. Open pairing to try again." : "Pairing ended. Open pairing to try again."); return;
    }
    if (type == "pairing_unavailable") {
        pair_status_.set_text(event.get("reason") == "limit" ? "Pairing attempt limit reached. Restart the server to try again." : event.get("reason") == "busy" ? "A pairing request is already open." : "Wait a few seconds before opening pairing again."); return;
    }
    if (type == "security" || type == "trusted_security") {
        const bool remembered = type == "trusted_security";
        if (remembered != settings_.remember) { stop_server(); return; }
        const auto pin = event.get("fingerprint"), code = event.get("pairing_code");
        if (!hex_string(pin, 64) || (remembered ? !code.empty() : !hex_string(code, 32))) { append_log("Invalid server pairing information; connection details withheld."); return; }
        pin_ = pin; code_ = code; fingerprint_.set_text(pin_); pairing_code_.set_text(code_);
        std::vector<std::string> addresses;
        if (settings_.transport == "lan") addresses = local_endpoints(settings_.port);
        else {
            const auto ip = event.get("endpoint");
            const bool v6 = ip.find(':') != ip.npos;
            if (ip.empty() || ip.size() >= 46 || ip.find_first_not_of("abcdef0123456789:.") != ip.npos ||
                (settings_.transport == "usb" && !v6) || !g_hostname_is_ip_address(ip.c_str())) {
                stop_server(); return;
            }
            addresses = {(v6 ? "[" + ip + "]" : ip) + ":" + std::to_string(settings_.port)};
        }
        // Manual addresses are a fallback, not a typing task for USB users.
        address_details_.set_expanded(settings_.transport == "tunnel" || !settings_.discovery);
        primary_endpoint_ = addresses.empty() ? "" : addresses.front();
        std::string text; for (const auto& address : addresses) { if (!text.empty()) text += '\n'; text += address; }
        endpoints_.set_text(text.empty() ? "No active IPv4 network address found. Connect to the same network as your headset." : text);
        pairing_hint_.set_text(remembered ?
            "On the headset choose the same connection type. Compare the digits on both devices before approving." :
            "Compare the full fingerprint on the headset before pairing. This code authorizes only the current server session.");
        initializing_identity_ = false;
        pair_open_button_.set_sensitive(listener_ready_ && server_.running() && !server_.stopping());
        pair_status_.set_text("Choose Pair a headset here first.");
        copy_code_.set_sensitive(!remembered); copy_pin_.set_sensitive(!remembered); copy_endpoint_.set_sensitive(!primary_endpoint_.empty()); reveal_code_.set_sensitive(!remembered);
        legacy_pairing_->set_visible(!remembered);
        if (remembered) {
            pairing_hint_.set_text("Trusted PCs compare a code once. The network address may change.");
            // The headset may need the PC ID when the network or USB scope
            // changed. Keep it visible even while the pairing window is open.
            pc_id_.set_text("PC  " + pin.substr(0, 4) + " " + pin.substr(4, 4));
            pc_id_.set_visible(true);
            pair_status_.set_text("Only new headsets need pairing.");
            server_.pairing_command("PAIR_LIST");
        }
    }
    const int monitor = event.number("monitor", -1);
    if ((type == "stream" || type == "capability") && (monitor < 0 || monitor >= 3)) return;
    if (type == "stream") {
        std::string codec = event.get("codec"); if (codec != "h264" && codec != "hevc") codec = "unknown";
        std::string encoder = event.get("encoder");
        if (encoder.size() > 64 || !std::all_of(encoder.begin(), encoder.end(), [](unsigned char c) { return std::isalnum(c) || c == '_' || c == '-'; })) encoder = "unknown";
        streams_[monitor] = "Screen " + std::to_string(monitor + 1) + ": " + std::to_string(event.number("width")) + " × " + std::to_string(event.number("height")) + " · " + std::to_string(event.number("fps")) + " fps · " + codec + " · " + encoder;
        record_event(streams_[monitor]); update_stream_summary();
    } else if (type == "capability") {
        input_available_[monitor] = event.number("input_available") == 1;
        input_active_[monitor] = event.number("input_active") == 1;
        audio_active_[monitor] = event.number("audio_active") == 1;
        update_actions(); update_stream_summary();
    }
    if (server_.stopping()) return;
    if (state == "starting") set_status("Starting server…", "Initializing the private session.", "busy");
    else if (state == "requesting_access") set_status("Choose what to share", "Select a screen or window in the system dialog.", "busy");
    else if (state == "listening") {
        listener_ready_ = true; update_actions();
        set_status("Ready for your headset", settings_.remember ?
            "Remembered headsets can reconnect." : "Pairing ends when you stop sharing.", "ready");
        startup_timer_.disconnect(); notice_.set_visible(false);
    } else if (state == "connected") {
        listener_ready_ = true; update_actions();
        set_status("Headset connected", "Your headset is connected. Activity shows the active streams.", "ready"); startup_timer_.disconnect(); notice_.set_visible(false);
    } else if (state == "error") {
        had_error_ = true;
        listener_ready_ = false;
        const auto reason = event.get("reason");
        const bool usb_setup = reason == "usb_setup" && settings_.transport == "usb";
        const bool vpn_setup = reason == "vpn_setup" && settings_.transport == "tunnel";
        // An explicit first-time opt-in may survive *only* a failed route
        // preflight before the server has even tried to create the key store.
        if ((usb_setup || vpn_setup) && initializing_identity_ && pin_.empty() && settings_.remember)
            request_new_identity_ = true;
        initializing_identity_ = false;
        if (usb_setup) session_error_ = "Choose USB cable on Quest, allow USB access and check the data cable. Then start sharing again.";
        else if (vpn_setup) session_error_ = "Connect one private VPN tunnel with MTU 1280 or higher and start sharing again.";
        else if (reason == "usb_lost") session_error_ = "USB disconnected. Reconnect the cable and approve USB access on Quest.";
        else if (reason == "vpn_lost") session_error_ = "The VPN changed or disconnected. Restore the private connection.";
        else if (reason == "identity_unavailable") session_error_ = "Cannot open remembered devices. Check the private key store before trying again.";
        update_actions();
        set_status("Sharing needs attention", session_error_.empty() ? "See Activity for details." : session_error_, "error");
        if (!event.get("message").empty()) append_log(event.get("message"));
        if (!event.get("reason").empty()) append_log(event.get("reason"));
    } else if (state == "stopped") {
        listener_ready_ = false; update_actions();
        set_status("Finishing shutdown…", "Waiting for the server process to exit.", "busy");
    }
    if (state == "starting" || state == "requesting_access" || state == "listening" || state == "connected" || state == "error" || state == "stopped") record_event(state);
}
void MainWindow::on_exit(int status, bool requested) {
    startup_timer_.disconnect(); clear_security(); update_connection(); update_actions();
    connection_scroll_.get_vadjustment()->set_value(0);
    bool failed = !requested && (had_error_ || !WIFEXITED(status) || WEXITSTATUS(status) != 0);
    if (failed) {
        set_status("Sharing stopped", session_error_.empty() ? "Check Activity for details before starting again." : session_error_, "error");
        record_event("Unexpected exit: " + std::to_string(WIFEXITED(status) ? WEXITSTATUS(status) : WIFSIGNALED(status) ? 128 + WTERMSIG(status) : status));
    } else {
        set_status("Session stopped", "Capture and remote input are off.", "idle"); record_event("Stopped");
    }
    streams_.clear(); input_available_.clear(); input_active_.clear(); audio_active_.clear(); update_stream_summary();
    if (closing_) hide();
}
void MainWindow::update_actions() {
    bool running = server_.running(), stopping = server_.stopping();
    pair_open_button_.set_sensitive(running && listener_ready_ && !stopping && !pin_.empty());
    settings_box_.set_sensitive(!running);
    settings_box_.set_visible(!running);
    pairing_box_.set_visible(running && listener_ready_ && !stopping);
    update_controls();
    start_button_.set_label(stopping ? "Stopping…" : running ? "Stop sharing" : "Start sharing");
    start_button_.remove_css_class("suggested-action"); start_button_.remove_css_class("destructive-action");
    start_button_.add_css_class(running ? "destructive-action" : "suggested-action");
    live_input_box_.set_visible(running);
    const bool available = settings_.remote_input && std::any_of(input_available_.begin(), input_available_.end(), [](const auto& item) { return item.second; });
    const bool active = std::any_of(input_active_.begin(), input_active_.end(), [](const auto& item) { return item.second; });
    live_switch_update_ = true; live_input_.set_active(active); live_switch_update_ = false;
    live_input_.set_sensitive(available && !stopping);
    live_input_label_.set_text(!settings_.remote_input ? "View-only session. Remote control is off." : !available ? "Remote control is not available in this session." : active ? "Remote control is allowed. Switch off to block all headset input." : "Remote control is blocked. Viewing continues.");
}
void MainWindow::set_status(const std::string& title, const std::string& detail, const std::string& color) {
    status_title_.set_text(title); status_detail_.set_text(detail);
    for (const auto* cls : {"idle", "busy", "ready", "error"}) status_badge_.remove_css_class(cls);
    status_badge_.add_css_class(color);
    status_badge_.set_text(color == "idle" ? "Stopped" : color == "error" ? "Needs attention" : color == "ready" ? title == "Headset connected" ? "Connected" : "Listening" : "Working");
}
void MainWindow::append_log(const std::string& text) {
    std::istringstream lines(text);
    std::string line;
    while (std::getline(lines, line)) {
        log_lines_.push_back(timestamp() + "  " + sanitize_log(line));
        while (log_lines_.size() > 300) log_lines_.pop_front();
    }
    // Batch GTK text-buffer work so a chatty child cannot monopolize the UI.
    if (!log_timer_.connected()) log_timer_ = Glib::signal_timeout().connect([this] {
        std::string content;
        for (const auto& entry : log_lines_) content += entry + '\n';
        log_buffer_->set_text(content); auto mark = log_buffer_->get_insert(); if (preferences_.auto_scroll) log_view_.scroll_to(mark);
        return false;
    }, 100);
}
void MainWindow::record_event(const std::string& text) {
    if (diagnostic_events_.size() >= 200) diagnostic_events_.erase(diagnostic_events_.begin());
    diagnostic_events_.push_back(timestamp() + " " + text); append_log(text);
}
void MainWindow::update_stream_summary() {
    if (!server_.running()) { stream_summary_.set_text("No active session. Capture details appear only after the server reports them."); return; }
    std::string text;
    for (const auto& [monitor, stream] : streams_) {
        text += stream + '\n';
        auto a = audio_active_.find(monitor), i = input_active_.find(monitor);
        if (a != audio_active_.end() || i != input_active_.end()) text += "  System sound: " + std::string(a != audio_active_.end() && a->second ? "active" : "inactive") + " · Remote input: " + std::string(i != input_active_.end() && i->second ? "allowed" : "blocked") + '\n';
    }
    stream_summary_.set_text(text.empty() ? "Waiting for the server to report capture and encoder details…" : text);
}
void MainWindow::clear_security() {
    listener_ready_ = false;
    initializing_identity_ = false;
    pc_id_.set_visible(false); pc_id_.set_text("");
    trusted_box_.set_visible(false);
    while (auto* widget = trusted_box_.get_first_child()) trusted_box_.remove(*widget);
    if (legacy_pairing_) legacy_pairing_->set_visible(settings_.transport == "lan" && !settings_.remember);
    address_details_.set_expanded(false);
    if (legacy_pairing_) legacy_pairing_->set_expanded(false);
    reset_pairing_request(); pairing_open_ = false;
    pair_open_button_.set_label("Pair a headset"); pair_open_button_.set_sensitive(false);
    pair_status_.set_text("Start the server before pairing.");
    pin_.clear(); std::fill(code_.begin(), code_.end(), '\0'); code_.clear(); primary_endpoint_.clear();
    pairing_code_.set_text(""); pairing_code_.set_placeholder_text("Available after Start"); fingerprint_.set_text("No active session"); endpoints_.set_text("Start the server to see connection addresses.");
    copy_code_.set_sensitive(false); copy_pin_.set_sensitive(false); copy_endpoint_.set_sensitive(false);
    reveal_code_.set_active(false); reveal_code_.set_sensitive(false);
    pairing_hint_.set_text("Pairing is required. metuxa does not fall back to an unprotected connection.");
}
void MainWindow::copy_text(const std::string& text, const std::string& description) {
    if (text.empty()) return;
    get_clipboard()->set_text(text); notice_.set_text(description); notice_.set_visible(true);
}
void MainWindow::save_diagnostics() {
    diagnostics_button_.set_sensitive(false);
    file_dialog_ = Gtk::FileDialog::create(); file_dialog_->set_title("Save metuxa diagnostics"); file_dialog_->set_initial_name("metuxa-diagnostics.txt");
    file_dialog_->save(*this, sigc::track_obj([this](const Glib::RefPtr<Gio::AsyncResult>& result) {
        diagnostics_button_.set_sensitive(true);
        try {
            auto file = file_dialog_->save_finish(result);
            if (file) {
                auto report = diagnostic_report(settings_, diagnostic_events_);
                // File choice is explicit; no automatic home-directory exports.
                std::string etag; file->replace_contents(report, "", etag, false, Gio::File::CreateFlags::PRIVATE);
                notice_.set_text("Diagnostics saved without credentials, addresses, captured content, or raw logs."); notice_.set_visible(true);
            }
        } catch (const Glib::Error& error) {
            if (!error.matches(GTK_DIALOG_ERROR, GTK_DIALOG_ERROR_DISMISSED) && !error.matches(G_IO_ERROR, G_IO_ERROR_CANCELLED)) {
                notice_.set_text("Could not save diagnostics. Choose a writable local file and try again."); notice_.set_visible(true);
            }
        }
    }, *this), dialogs_cancel_);
}
bool MainWindow::close_requested() {
    save_app_preferences();
    if (update_job_ && update_job_->action == 3 && !update_job_->done) {
        update_status_.set_text("Finishing the update. Close metuxa when this completes."); open_preferences(); return true;
    }
    if (!server_.running()) {
        save_timer_.disconnect(); std::string error; save_settings(settings_path(), read_widgets(), error); return false;
    }
    if (closing_ || confirming_close_) return true;
    confirming_close_ = true;
    close_dialog_ = Gtk::AlertDialog::create("Stop sharing and close metuxa?");
    close_dialog_->set_detail("This closes the server, disconnects the headset, and stops capture and remote control.");
    close_dialog_->set_buttons({"Keep sharing", "Stop and close"}); close_dialog_->set_cancel_button(0); close_dialog_->set_default_button(0);
    close_dialog_->choose(*this, sigc::track_obj([this](const Glib::RefPtr<Gio::AsyncResult>& result) {
        confirming_close_ = false;
        try {
            if (close_dialog_->choose_finish(result) == 1) {
                closing_ = true;
                if (server_.running()) stop_server(); else hide();
            }
        } catch (const Glib::Error&) {}
    }, *this), dialogs_cancel_);
    return true;
}
