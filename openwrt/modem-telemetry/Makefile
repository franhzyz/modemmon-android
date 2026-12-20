include $(TOPDIR)/rules.mk

PKG_NAME:=modem-telemetry
PKG_VERSION:=2.8.0
PKG_RELEASE:=2
PKG_MAINTAINER:=franhzyz
PKG_LICENSE:=MIT

include $(INCLUDE_DIR)/package.mk

# PKGARCH:=all действует только внутри блока пакета (как у остальных noarch-пакетов OpenWrt):
# снаружи его затирает Package/Default архитектурой сборки.
define Package/modem-telemetry
  SECTION:=net
  CATEGORY:=Network
  TITLE:=Modem telemetry for ModemMon: collector, token-protected CGI, admin ACL, mmterm
  URL:=https://github.com/franhzyz/modemmon-android
  DEPENDS:=+medvemodem
  PKGARCH:=all
endef

define Package/modem-telemetry/description
  Telemetry collector for the ModemMon app. The app itself reads the modem
  through the MedveModem engine under the medvemodem-app login (no shell, no
  files) and installs nothing on the router; this package adds what only the
  router owner can: the token-protected /cgi-bin/modem-telemetry fallback, the
  mmterm terminal backend and the rpcd group modemmon-admin for the app's
  opt-in administrator mode (root login only). That group is full administrator
  access, the equivalent of root (file exec /bin/sh, writes to /etc/config/*):
  it restricts nothing, it is what the administrator mode runs on. Works with
  RNDIS modems (Fibocom FM350-GL and similar) invisible to ModemManager.
endef

define Package/modem-telemetry/conffiles
/etc/config/modem-telemetry
endef

define Build/Prepare
	mkdir -p $(PKG_BUILD_DIR)
endef

define Build/Compile
endef

define Package/modem-telemetry/install
	$(INSTALL_DIR) $(1)/usr/bin $(1)/usr/libexec/modemmon
	$(INSTALL_BIN) ./files/usr/bin/modem-telemetry.sh $(1)/usr/bin/
	$(INSTALL_BIN) ./files/usr/bin/modem-telemetry-iface.sh $(1)/usr/bin/
	$(INSTALL_BIN) ./files/usr/libexec/modemmon/mmterm $(1)/usr/libexec/modemmon/
	$(INSTALL_DIR) $(1)/etc/init.d $(1)/etc/config
	$(INSTALL_BIN) ./files/etc/init.d/modem-telemetry $(1)/etc/init.d/
	$(INSTALL_CONF) ./files/etc/config/modem-telemetry $(1)/etc/config/
	$(INSTALL_DIR) $(1)/usr/share/rpcd/acl.d $(1)/www/cgi-bin
	$(INSTALL_DATA) ./files/usr/share/rpcd/acl.d/modemmon-admin.json $(1)/usr/share/rpcd/acl.d/
	$(INSTALL_BIN) ./files/www/cgi-bin/modem-telemetry $(1)/www/cgi-bin/
endef

# Files that ModemMon app versions before 2.8 copied to the router themselves,
# outside any package: the wide modemmon ACL (root-shell) and /usr/bin/mmterm.
# Both are replaced by this package: acl.d/modemmon-admin.json and mmterm in
# /usr/libexec/modemmon. Copies owned by the previous package version are
# already removed by the package manager before this script runs.
define Package/modem-telemetry/postinst
[ -n "$${IPKG_INSTROOT}" ] && exit 0
rm -f /usr/share/rpcd/acl.d/modemmon.json
rm -f /usr/bin/mmterm
exit 0
endef

$(eval $(call BuildPackage,modem-telemetry))
