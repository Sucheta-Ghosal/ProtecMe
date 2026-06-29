namespace ProtecMe.AlertService.Models;

public class AlertRequest
{
    public string? IncidentId { get; set; }
    public string? UserId     { get; set; }
    public string? Location   { get; set; }
}
