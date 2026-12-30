<#--
  The set-up of the second factor. The page of Keycloak gives its fields no name for a screen reader.
  ci/test-keycloak-realm.sh compares the hash of that page: when it changes, read it and then this one.
  Keycloak escapes each value of this file for HTML. Never switch that off here.
-->
<#import "template.ftl" as layout>
<#import "field.ftl" as field>
<#import "buttons.ftl" as buttons>
<#import "password-commons.ftl" as passwordCommons>
<#assign isManual = (mode!"") == "manual">
<@layout.registrationLayout displayMessage=!messagesPerField.existsError("totp", "userLabel"); section>
  <#if section == "header">
    ${msg("loginTotpTitle")}
  <#elseif section == "form">
    <ol id="kc-totp-settings">
      <li>
        <p>${msg("loginTotpStep1")}</p>
        <ul>
          <#-- Keycloak gives them in an order that changes. -->
          <#list totp.supportedApplications?sort as app>
            <li>${msg(app)}</li>
          </#list>
        </ul>
        <p>${msg("loginTotpOtherApps")}</p>
      </li>
      <#if isManual>
        <li>
          <p>${msg("loginTotpManualStep2")}</p>
          <p id="kc-totp-secret-key">${totp.totpSecretEncoded}</p>
          <p><a href="${totp.qrUrl}" id="mode-barcode">${msg("loginTotpScanBarcode")}</a></p>
        </li>
        <li>
          <p>${msg("loginTotpManualStep3")}</p>
          <ul>
            <li>${msg("loginTotpType")}: ${msg("loginTotp." + totp.policy.type)}</li>
            <li>${msg("loginTotpAlgorithm")}: ${totp.policy.getAlgorithmKey()}</li>
            <li>${msg("loginTotpDigits")}: ${totp.policy.digits}</li>
            <#-- The realm permits only codes by time (T-ARC-19). -->
            <li>${msg("loginTotpInterval")}: ${totp.policy.period}</li>
          </ul>
        </li>
      <#else>
        <li>
          <p>${msg("loginTotpStep2")}</p>
          <img id="kc-totp-secret-qr-code" src="data:image/png;base64, ${totp.totpSecretQrCode}" alt="${msg("loginTotpPicture")}">
          <p><a href="${totp.manualUrl}" id="mode-manual">${msg("loginTotpUnableToScan")}</a></p>
        </li>
      </#if>
      <li>
        <p>${msg("loginTotpStep3")}</p>
      </li>
    </ol>
    <form id="kc-totp-settings-form" class="${properties.kcFormClass}" action="${url.loginAction}" method="post" novalidate="novalidate">
      <@field.input name="totp" label=msg("authenticatorCode") autocomplete="one-time-code" />
      <#-- A person with one phone needs no name for it. -->
      <#assign nameOfTheField = (totp.otpCredentials?size == 0)?then("loginTotpDeviceNameOptional", "loginTotpDeviceName")>
      <@field.input name="userLabel" label=msg(nameOfTheField) />
      <input type="hidden" id="totpSecret" name="totpSecret" value="${totp.totpSecret}">
      <#if isManual><input type="hidden" name="mode" value="manual"></#if>
      <@passwordCommons.logoutOtherSessions />
      <@buttons.actionGroup>
        <@buttons.button id="saveTOTPBtn" label="doSubmit" />
      </@buttons.actionGroup>
    </form>
  </#if>
</@layout.registrationLayout>
