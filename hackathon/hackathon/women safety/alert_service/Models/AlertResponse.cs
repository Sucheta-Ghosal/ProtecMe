namespace ProtecMe.AlertService.Models;

public class AlertResponse
{
    public string IncidentId    { get; set; } = "";
    public SmsResult Sms        { get; set; } = new();
    public List<NearbyUser> NearbyUsers { get; set; } = new();
    public int NotifiedCount    { get; set; }
    public string Message       { get; set; } = "";
    public string MapsLink      { get; set; } = "";
    public string Time          { get; set; } = "";
}

public class SmsResult
{
    public string Guardian { get; set; } = "sent";
    public string Police   { get; set; } = "sent";
}

public class NearbyUser
{
    public string Id        { get; set; } = "";
    public string Name      { get; set; } = "";
    public int    DistanceM { get; set; }
}
