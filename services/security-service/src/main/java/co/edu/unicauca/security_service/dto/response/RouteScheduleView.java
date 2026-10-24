package co.edu.unicauca.security_service.dto.response;

import java.util.List;

public record RouteScheduleView(String time, List<Integer> days) {}
