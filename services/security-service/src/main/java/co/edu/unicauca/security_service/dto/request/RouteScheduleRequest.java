package co.edu.unicauca.security_service.dto.request;

import java.util.List;

public record RouteScheduleRequest(String time, List<Integer> days) {}
