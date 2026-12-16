// SPDX-License-Identifier: MIT
#include "main_window.hpp"

namespace xr = metuxa::control::xr;
namespace {
constexpr std::array<xr::Route,3> routes{xr::Route::wivrn, xr::Route::wivrn_flatpak, xr::Route::alvr};
constexpr std::array<const char*,3> names{"WiVRn", "WiVRn · Flatpak", "ALVR"};
}

void MainWindow::build_pcvr() {
    pcvr_window_.set_title("PC VR companions");
    pcvr_window_.set_default_size(572, 640);
    pcvr_window_.set_transient_for(*this);
    pcvr_window_.set_modal(true);
    pcvr_window_.set_hide_on_close(true);
    pcvr_window_.set_destroy_with_parent(true);
    auto* header = Gtk::make_managed<Gtk::HeaderBar>();
    header->set_title_widget(label("PC VR companions", "section-title"));
    pcvr_window_.set_titlebar(*header);
    auto* scroll = Gtk::make_managed<Gtk::ScrolledWindow>();
    scroll->set_policy(Gtk::PolicyType::NEVER, Gtk::PolicyType::AUTOMATIC);
    auto* page = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 18);
    page->set_margin(24);
    page->append(label("For VR games, open one matching app on your PC and Quest. "
        "Desktop panels, paired devices and streaming settings stay in metuxa."));
    auto* group = &section("OpenXR");
    for (std::size_t i=0; i<routes.size(); ++i) {
        const auto route = routes[i];
        if (route == xr::Route::alvr) group = &section("SteamVR");
        auto* card = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::HORIZONTAL, 16);
        card->add_css_class("setting-group");
        auto* summary = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::VERTICAL, 4);
        summary->set_margin(14);
        summary->append(label(names[i]));
        auto& hint = pcvr_status_[i];
        hint.set_wrap(true); hint.set_xalign(0);
        hint.set_hexpand(true); hint.add_css_class("setting-detail");
        summary->append(hint); card->append(*summary);
        auto& launch = pcvr_launch_[i];
        launch.set_label("Open");
        launch.set_valign(Gtk::Align::CENTER);
        launch.set_margin_end(14);
        const auto text = std::string("Open ") + names[i];
        gtk_accessible_update_property(GTK_ACCESSIBLE(launch.gobj()),
                                       GTK_ACCESSIBLE_PROPERTY_LABEL, text.c_str(), -1);
        launch.signal_clicked().connect([this,route] { confirm_pcvr(route); });
        card->append(launch); group->append(*card);
        if (route == xr::Route::wivrn) continue;
        auto* links = Gtk::make_managed<Gtk::Box>(Gtk::Orientation::HORIZONTAL, 12);
        links->append(*Gtk::make_managed<Gtk::LinkButton>(xr::setup_guide(route), "Setup guide"));
        links->append(*Gtk::make_managed<Gtk::LinkButton>(xr::quest_store(route), "Quest app"));
        group->append(*links);
        page->append(*group);
    }
    pcvr_detail_.set_xalign(0); pcvr_detail_.set_wrap(true);
    pcvr_detail_.add_css_class("permission-note");
    page->append(pcvr_detail_);
    scroll->set_child(*page);
    pcvr_window_.set_child(*scroll);
    auto keys=Gtk::EventControllerKey::create();
    keys->signal_key_pressed().connect([this](guint key, guint, Gdk::ModifierType) {
        if (key != GDK_KEY_Escape || pcvr_confirm_) return false;
        pcvr_window_.hide(); return true;
    },false);
    pcvr_window_.add_controller(keys);
}

void MainWindow::open_pcvr() {
    const auto host = xr::probe();
    const bool sharing = server_.running();
    for (std::size_t i=0; i<routes.size(); ++i) {
        pcvr_status_[i].set_text(xr::status(host, routes[i]));
        pcvr_launch_[i].set_sensitive(!sharing && host.available(routes[i]));
    }
    pcvr_detail_.set_text(sharing ? "Stop desktop sharing before opening a VR dashboard." :
        "Opening the dashboard requires confirmation. You control setup, pairing and exit in that app.");
    pcvr_window_.present();
}

void MainWindow::confirm_pcvr(xr::Route route) {
    if (pcvr_confirm_ || !pcvr_window_.get_visible()) return;
    if (server_.running()) { pcvr_detail_.set_text(xr::message(xr::Result::sharing)); return; }
    pcvr_confirm_ = Gtk::AlertDialog::create(route == xr::Route::alvr ?
        "Open ALVR for SteamVR?" : route == xr::Route::wivrn_flatpak ?
        "Open WiVRn in Flatpak?" : "Open WiVRn for OpenXR?");
    pcvr_confirm_->set_detail(xr::disclosure(route));
    pcvr_confirm_->set_buttons({"Cancel","Open dashboard"});
    pcvr_confirm_->set_cancel_button(0);
    pcvr_confirm_->set_default_button(0);
    pcvr_confirm_->choose(pcvr_window_, sigc::track_obj([this,route](const Glib::RefPtr<Gio::AsyncResult>& reply) {
        auto dialog = std::move(pcvr_confirm_);
        try {
            if (dialog->choose_finish(reply) != 1 || closing_ || !pcvr_window_.get_visible()) return;
            const auto result = xr::launch(route, xr::Consent::confirmed, server_.running());
            pcvr_detail_.set_text(xr::message(result));
            if (result == xr::Result::requested)
                for (auto& button : pcvr_launch_) button.set_sensitive(false);
        } catch (const Glib::Error&) { /* Cancelled. Never auto-launch. */ }
    }, *this), dialogs_cancel_);
}
