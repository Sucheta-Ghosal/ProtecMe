using ProtecMe.AlertService.Models;

namespace ProtecMe.AlertService.Services;

public interface INearbyUsersService
{
    List<NearbyUser> Find(string location, int radiusM = 500);
}

/// <summary>
/// Mock nearby-users finder. In production this would be an Azure Maps
/// geospatial query against a real user index.
/// </summary>
public class NearbyUsersService : INearbyUsersService
{
    private static readonly (string Id, string Name, bool Verified)[] MockUsers =
    {
        ("u-101", "Aarti S.",  true ),
        ("u-102", "Rahul M.",  true ),
        ("u-103", "Sneha K.",  true ),
        ("u-104", "Vikram P.", false), // filtered out
        ("u-105", "Priya D.",  true ),
    };

    private readonly ILogger<NearbyUsersService> _log;
    private readonly Random _rand = new();

    public NearbyUsersService(ILogger<NearbyUsersService> log) => _log = log;

    public List<NearbyUser> Find(string location, int radiusM = 500)
    {
        var nearby = MockUsers
            .Where(u => u.Verified)
            .Select(u => new NearbyUser
            {
                Id        = u.Id,
                Name      = u.Name,
                DistanceM = 50 + _rand.Next(0, radiusM),
            })
            .OrderBy(u => u.DistanceM)
            .ToList();

        _log.LogInformation("👥 [NEARBY] {Count} verified users notified near {Loc}",
            nearby.Count, location);
        foreach (var u in nearby)
            _log.LogInformation("   - {Name} ({Dist} m)", u.Name, u.DistanceM);

        return nearby;
    }
}
