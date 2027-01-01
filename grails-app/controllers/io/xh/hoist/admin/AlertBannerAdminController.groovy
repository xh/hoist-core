package io.xh.hoist.admin

import io.xh.hoist.BaseController
import io.xh.hoist.security.AccessRequiresRole

@AccessRequiresRole('HOIST_ADMIN_READER')
class AlertBannerAdminController extends BaseController {

    def alertBannerService

    def alertSpec() {
        renderJSON(alertBannerService.alertSpec)
    }

    def alertPresets() {
        renderJSON(alertBannerService.alertPresets)
    }

    @AccessRequiresRole('HOIST_ADMIN')
    def setAlertSpec() {
        alertBannerService.setAlertSpec(parseRequestJSON())
        renderSuccess()
    }

    @AccessRequiresRole('HOIST_ADMIN')
    def setAlertPresets() {
        alertBannerService.setAlertPresets(parseRequestJSONArray())
        renderSuccess()
    }
}
