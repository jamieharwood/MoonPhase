package org.iHarwood.devices;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Pretty paths for the devices page and a virtual display. The files live in static resources. */
@Controller
@ConditionalOnWebApplication
public class DevicePageController {

    @GetMapping("/devices")
    public String devices() {
        return "forward:/devices.html";
    }

    @GetMapping("/device")
    public String device() {
        return "forward:/device.html";
    }
}
